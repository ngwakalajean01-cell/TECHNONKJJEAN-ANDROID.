
CREATE OR REPLACE FUNCTION public.private_send_message(
  p_session_token text, p_conversation_id uuid, p_message_type text,
  p_body text, p_media_path text, p_media_mime_type text, p_client_message_id uuid
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_sender uuid;
  v_recipient uuid;
  v_allow_offline boolean;
  v_online boolean;
BEGIN
  v_sender := private.private_session_user_id(p_session_token);
  SELECT m.user_id INTO v_recipient
  FROM private.private_conversations c
  JOIN private.private_conversation_members m ON m.conversation_id = c.id
  WHERE c.id = p_conversation_id AND c.conversation_type = 'direct'
    AND m.user_id <> v_sender
  LIMIT 1;

  IF v_recipient IS NOT NULL AND EXISTS (
    SELECT 1 FROM private.private_user_blocks b
    WHERE (b.blocker_user_id = v_sender AND b.blocked_user_id = v_recipient)
       OR (b.blocker_user_id = v_recipient AND b.blocked_user_id = v_sender)
  ) THEN
    RAISE EXCEPTION 'Cette personne est bloquée. Aucun message ne peut être envoyé.';
  END IF;

  IF v_recipient IS NOT NULL THEN
    INSERT INTO private.private_user_authorizations(user_id)
    VALUES(v_recipient) ON CONFLICT(user_id) DO NOTHING;
    SELECT auth_offline_messages INTO v_allow_offline
    FROM private.private_user_authorizations WHERE user_id = v_recipient;
    SELECT EXISTS(
      SELECT 1 FROM private.private_call_presence pr
      WHERE pr.user_id = v_recipient AND pr.last_seen_at > now()-interval '30 seconds'
    ) INTO v_online;
    IF NOT coalesce(v_online,false) AND NOT coalesce(v_allow_offline,true) THEN
      RAISE EXCEPTION 'Cette personne n’autorise pas les messages lorsqu’elle est hors ligne.';
    END IF;
  END IF;

  RETURN private.private_send_message_impl(
    p_session_token,p_conversation_id,p_message_type,p_body,
    p_media_path,p_media_mime_type,p_client_message_id
  );
END;
$function$;

CREATE OR REPLACE FUNCTION private.private_clear_direct_messages_impl(
  p_session_token text, p_conversation_id uuid, p_scope text
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user_id uuid;
  v_count integer := 0;
  v_media_paths jsonb := '[]'::jsonb;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);
  IF v_user_id IS NULL THEN RAISE EXCEPTION 'Session invalide ou expirée.'; END IF;
  IF p_scope NOT IN ('all', 'mine', 'friend', 'none') THEN
    RAISE EXCEPTION 'Option de suppression invalide.';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM private.private_conversations c
    JOIN private.private_conversation_members m ON m.conversation_id = c.id
    WHERE c.id = p_conversation_id AND c.conversation_type = 'direct'
      AND m.user_id = v_user_id AND m.left_at IS NULL
  ) THEN RAISE EXCEPTION 'Cette conversation privée est introuvable.'; END IF;

  IF p_scope = 'all' THEN
    SELECT coalesce(
      jsonb_agg(jsonb_build_object('message_id', m.id, 'media_path', m.media_path)),
      '[]'::jsonb
    ) INTO v_media_paths
    FROM private.private_messages m
    WHERE m.conversation_id = p_conversation_id
      AND m.deleted_at IS NULL
      AND nullif(trim(m.media_path), '') IS NOT NULL;

    UPDATE private.private_messages
       SET deleted_at = now()
     WHERE conversation_id = p_conversation_id AND deleted_at IS NULL;
    GET DIAGNOSTICS v_count = ROW_COUNT;
  ELSIF p_scope IN ('mine', 'friend') THEN
    INSERT INTO private.private_message_user_deletions(user_id, conversation_id, message_id)
    SELECT v_user_id, m.conversation_id, m.id
    FROM private.private_messages m
    WHERE m.conversation_id = p_conversation_id
      AND m.deleted_at IS NULL
      AND ((p_scope = 'mine' AND m.sender_user_id = v_user_id)
        OR (p_scope = 'friend' AND m.sender_user_id <> v_user_id))
    ON CONFLICT (user_id, message_id) DO UPDATE SET deleted_at = now();
    GET DIAGNOSTICS v_count = ROW_COUNT;
  END IF;

  RETURN jsonb_build_object(
    'success', true,
    'scope', p_scope,
    'affected', v_count,
    'media_paths', v_media_paths
  );
END;
$function$;

GRANT EXECUTE ON FUNCTION public.private_send_message(text, uuid, text, text, text, text, uuid) TO anon, authenticated;
