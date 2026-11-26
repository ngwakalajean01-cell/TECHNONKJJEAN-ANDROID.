
CREATE TABLE IF NOT EXISTS private.private_direct_conversation_settings (
  conversation_id uuid PRIMARY KEY REFERENCES private.private_conversations(id) ON DELETE CASCADE,
  disappearing_seconds integer NOT NULL DEFAULT 0
    CHECK (disappearing_seconds IN (0, 86400, 151200, 259200, 2592000)),
  updated_by uuid REFERENCES public.profiles(id) ON DELETE SET NULL,
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS private.private_user_blocks (
  blocker_user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  blocked_user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (blocker_user_id, blocked_user_id),
  CHECK (blocker_user_id <> blocked_user_id)
);

CREATE TABLE IF NOT EXISTS private.private_hidden_contacts (
  owner_user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  contact_user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_user_id, contact_user_id),
  CHECK (owner_user_id <> contact_user_id)
);

ALTER TABLE private.private_direct_conversation_settings ENABLE ROW LEVEL SECURITY;
ALTER TABLE private.private_user_blocks ENABLE ROW LEVEL SECURITY;
ALTER TABLE private.private_hidden_contacts ENABLE ROW LEVEL SECURITY;

CREATE OR REPLACE FUNCTION private.private_set_message_expiry()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_seconds integer := 0;
  v_type text;
BEGIN
  SELECT c.conversation_type INTO v_type
  FROM private.private_conversations c
  WHERE c.id = NEW.conversation_id;

  IF v_type = 'group' THEN
    SELECT coalesce(s.disappearing_seconds, 0) INTO v_seconds
    FROM private.private_conversations c
    LEFT JOIN private.private_group_settings s ON s.conversation_id = c.id
    WHERE c.id = NEW.conversation_id;
  ELSIF v_type = 'direct' THEN
    SELECT coalesce(s.disappearing_seconds, 0) INTO v_seconds
    FROM private.private_direct_conversation_settings s
    WHERE s.conversation_id = NEW.conversation_id;
  END IF;

  IF coalesce(v_seconds, 0) > 0 THEN
    NEW.expires_at := coalesce(NEW.expires_at, now() + make_interval(secs => v_seconds));
  ELSE
    NEW.expires_at := NULL;
  END IF;
  RETURN NEW;
END;
$function$;

CREATE OR REPLACE FUNCTION private.private_set_direct_ephemeral_impl(
  p_session_token text, p_conversation_id uuid, p_seconds integer
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);
  IF v_user_id IS NULL THEN RAISE EXCEPTION 'Session invalide ou expirée.'; END IF;
  IF p_seconds NOT IN (0, 86400, 151200, 259200, 2592000) THEN
    RAISE EXCEPTION 'Durée de messages éphémères non autorisée.';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM private.private_conversations c
    JOIN private.private_conversation_members m ON m.conversation_id = c.id
    WHERE c.id = p_conversation_id AND c.conversation_type = 'direct'
      AND m.user_id = v_user_id AND m.left_at IS NULL
  ) THEN RAISE EXCEPTION 'Cette conversation privée est introuvable.'; END IF;

  INSERT INTO private.private_direct_conversation_settings(
    conversation_id, disappearing_seconds, updated_by, updated_at
  ) VALUES (p_conversation_id, p_seconds, v_user_id, now())
  ON CONFLICT (conversation_id) DO UPDATE
    SET disappearing_seconds = EXCLUDED.disappearing_seconds,
        updated_by = EXCLUDED.updated_by,
        updated_at = now();

  RETURN jsonb_build_object('success', true, 'disappearing_seconds', p_seconds);
END;
$function$;

CREATE OR REPLACE FUNCTION public.private_set_direct_ephemeral(
  p_session_token text, p_conversation_id uuid, p_seconds integer
) RETURNS jsonb
LANGUAGE sql
SECURITY DEFINER
SET search_path TO ''
AS $function$
  SELECT private.private_set_direct_ephemeral_impl(p_session_token, p_conversation_id, p_seconds);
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

  RETURN jsonb_build_object('success', true, 'scope', p_scope, 'affected', v_count);
END;
$function$;

CREATE OR REPLACE FUNCTION public.private_clear_direct_messages(
  p_session_token text, p_conversation_id uuid, p_scope text
) RETURNS jsonb
LANGUAGE sql
SECURITY DEFINER
SET search_path TO ''
AS $function$
  SELECT private.private_clear_direct_messages_impl(p_session_token, p_conversation_id, p_scope);
$function$;

CREATE OR REPLACE FUNCTION private.private_manage_direct_contact_impl(
  p_session_token text, p_conversation_id uuid, p_action text
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user_id uuid;
  v_peer_id uuid;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);
  IF v_user_id IS NULL THEN RAISE EXCEPTION 'Session invalide ou expirée.'; END IF;
  IF p_action NOT IN ('remove_contact', 'hide_contact', 'block') THEN
    RAISE EXCEPTION 'Action de contact non autorisée.';
  END IF;

  SELECT peer.user_id INTO v_peer_id
  FROM private.private_conversations c
  JOIN private.private_conversation_members own
    ON own.conversation_id = c.id AND own.user_id = v_user_id AND own.left_at IS NULL
  JOIN private.private_conversation_members peer
    ON peer.conversation_id = c.id AND peer.user_id <> v_user_id AND peer.left_at IS NULL
  WHERE c.id = p_conversation_id AND c.conversation_type = 'direct'
  LIMIT 1;

  IF v_peer_id IS NULL THEN RAISE EXCEPTION 'Cette conversation privée est introuvable.'; END IF;

  IF p_action = 'remove_contact' THEN
    DELETE FROM private.private_contacts
    WHERE (owner_user_id = v_user_id AND contact_user_id = v_peer_id)
       OR (owner_user_id = v_peer_id AND contact_user_id = v_user_id);
  ELSIF p_action = 'hide_contact' THEN
    INSERT INTO private.private_hidden_contacts(owner_user_id, contact_user_id)
    VALUES (v_user_id, v_peer_id) ON CONFLICT DO NOTHING;
  ELSIF p_action = 'block' THEN
    INSERT INTO private.private_user_blocks(blocker_user_id, blocked_user_id)
    VALUES (v_user_id, v_peer_id) ON CONFLICT DO NOTHING;
  END IF;

  UPDATE private.private_conversation_members
     SET left_at = coalesce(left_at, now())
   WHERE conversation_id = p_conversation_id AND user_id = v_user_id;

  RETURN jsonb_build_object('success', true, 'action', p_action, 'contact_user_id', v_peer_id);
END;
$function$;

CREATE OR REPLACE FUNCTION public.private_manage_direct_contact(
  p_session_token text, p_conversation_id uuid, p_action text
) RETURNS jsonb
LANGUAGE sql
SECURITY DEFINER
SET search_path TO ''
AS $function$
  SELECT private.private_manage_direct_contact_impl(p_session_token, p_conversation_id, p_action);
$function$;

CREATE OR REPLACE FUNCTION private.private_get_contacts_impl(p_session_token text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user_id uuid;
  v_contacts jsonb;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);
  SELECT coalesce(jsonb_agg(to_jsonb(result_row) ORDER BY result_row.full_name), '[]'::jsonb)
    INTO v_contacts
  FROM (
    SELECT DISTINCT p.id AS user_id, p.full_name, p.phone, p.photo_path
    FROM private.private_contacts pc
    JOIN public.profiles p ON p.id = CASE
      WHEN pc.owner_user_id = v_user_id THEN pc.contact_user_id
      ELSE pc.owner_user_id
    END
    WHERE pc.status = 'accepted'
      AND (pc.owner_user_id = v_user_id OR pc.contact_user_id = v_user_id)
      AND NOT EXISTS (
        SELECT 1 FROM private.private_hidden_contacts h
        WHERE h.owner_user_id = v_user_id
          AND h.contact_user_id = p.id
      )
      AND NOT EXISTS (
        SELECT 1 FROM private.private_user_blocks b
        WHERE (b.blocker_user_id = v_user_id AND b.blocked_user_id = p.id)
           OR (b.blocker_user_id = p.id AND b.blocked_user_id = v_user_id)
      )
  ) result_row;
  RETURN jsonb_build_object('success', true, 'contacts', v_contacts);
END;
$function$;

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
    AND m.user_id <> v_sender AND m.left_at IS NULL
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

CREATE OR REPLACE FUNCTION private.private_create_direct_conversation_impl(
  p_session_token text, p_contact_user_id uuid
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user_id uuid;
  v_conversation_id uuid;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);
  IF p_contact_user_id IS NULL OR p_contact_user_id = v_user_id THEN
    RAISE EXCEPTION 'Contact invalide.';
  END IF;
  IF EXISTS (
    SELECT 1 FROM private.private_user_blocks b
    WHERE (b.blocker_user_id = v_user_id AND b.blocked_user_id = p_contact_user_id)
       OR (b.blocker_user_id = p_contact_user_id AND b.blocked_user_id = v_user_id)
  ) THEN RAISE EXCEPTION 'Cette personne est bloquée.'; END IF;
  IF NOT EXISTS (
    SELECT 1 FROM private.private_contacts pc
    WHERE pc.status = 'accepted'
      AND ((pc.owner_user_id = v_user_id AND pc.contact_user_id = p_contact_user_id)
        OR (pc.owner_user_id = p_contact_user_id AND pc.contact_user_id = v_user_id))
  ) THEN RAISE EXCEPTION 'Vous devez d’abord accepter ce contact privé.'; END IF;

  SELECT c.id INTO v_conversation_id
  FROM private.private_conversations c
  WHERE c.conversation_type = 'direct'
    AND EXISTS (SELECT 1 FROM private.private_conversation_members m
      WHERE m.conversation_id = c.id AND m.user_id = v_user_id AND m.left_at IS NULL)
    AND EXISTS (SELECT 1 FROM private.private_conversation_members m
      WHERE m.conversation_id = c.id AND m.user_id = p_contact_user_id AND m.left_at IS NULL)
  LIMIT 1;

  IF v_conversation_id IS NULL THEN
    INSERT INTO private.private_conversations(conversation_type, created_by)
    VALUES ('direct', v_user_id) RETURNING id INTO v_conversation_id;
    INSERT INTO private.private_conversation_members(conversation_id, user_id, member_role)
    VALUES (v_conversation_id, v_user_id, 'member'),
           (v_conversation_id, p_contact_user_id, 'member');
  END IF;
  RETURN jsonb_build_object('success', true, 'conversation_id', v_conversation_id);
END;
$function$;

GRANT EXECUTE ON FUNCTION public.private_set_direct_ephemeral(text, uuid, integer) TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.private_clear_direct_messages(text, uuid, text) TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.private_manage_direct_contact(text, uuid, text) TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.private_send_message(text, uuid, text, text, text, text, uuid) TO anon, authenticated;
