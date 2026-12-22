-- Corrige les erreurs HTTP 400 constatées dans la navigation privée sécurisée.
-- 1) La pagination des comptes inscrits doit conserver last_activity pour le tri.
-- 2) L'envoi de messages doit exécuter ses contrôles dans un contexte SECURITY DEFINER.

CREATE OR REPLACE FUNCTION private.private_get_group_candidates_impl(
  p_session_token text,
  p_query text DEFAULT ''::text,
  p_limit integer DEFAULT 100,
  p_offset integer DEFAULT 0
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user_id uuid;
  v_query text := trim(coalesce(p_query, ''));
  v_limit integer := greatest(1, least(coalesce(p_limit, 100), 1000));
  v_offset integer := greatest(0, coalesce(p_offset, 0));
  v_candidates jsonb;
  v_total integer;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);

  IF length(v_query) = 1 THEN
    RETURN jsonb_build_object(
      'success', true, 'candidates', '[]'::jsonb,
      'total_count', 0, 'limit', v_limit, 'offset', v_offset
    );
  END IF;

  WITH frequent AS (
    SELECT om.user_id, max(c.last_message_at) AS last_activity
    FROM private.private_conversations c
    JOIN private.private_conversation_members mine
      ON mine.conversation_id = c.id
     AND mine.user_id = v_user_id
     AND mine.left_at IS NULL
    JOIN private.private_conversation_members om
      ON om.conversation_id = c.id
     AND om.user_id <> v_user_id
     AND om.left_at IS NULL
    WHERE c.conversation_type = 'direct'
    GROUP BY om.user_id
  ), eligible AS (
    SELECT p.id AS user_id, p.full_name, p.phone, p.photo_path,
           (f.user_id IS NOT NULL) AS is_frequent, f.last_activity
    FROM public.profiles p
    LEFT JOIN frequent f ON f.user_id = p.id
    WHERE p.id <> v_user_id
      AND p.is_active IS TRUE
      AND (v_query = '' OR p.full_name ILIKE '%' || v_query || '%'
           OR p.phone ILIKE '%' || v_query || '%')
  )
  SELECT count(*) INTO v_total FROM eligible;

  WITH frequent AS (
    SELECT om.user_id, max(c.last_message_at) AS last_activity
    FROM private.private_conversations c
    JOIN private.private_conversation_members mine
      ON mine.conversation_id = c.id
     AND mine.user_id = v_user_id
     AND mine.left_at IS NULL
    JOIN private.private_conversation_members om
      ON om.conversation_id = c.id
     AND om.user_id <> v_user_id
     AND om.left_at IS NULL
    WHERE c.conversation_type = 'direct'
    GROUP BY om.user_id
  ), eligible AS (
    SELECT p.id AS user_id, p.full_name, p.phone, p.photo_path,
           (f.user_id IS NOT NULL) AS is_frequent, f.last_activity
    FROM public.profiles p
    LEFT JOIN frequent f ON f.user_id = p.id
    WHERE p.id <> v_user_id
      AND p.is_active IS TRUE
      AND (v_query = '' OR p.full_name ILIKE '%' || v_query || '%'
           OR p.phone ILIKE '%' || v_query || '%')
  )
  SELECT coalesce(
    jsonb_agg(
      jsonb_build_object(
        'user_id', page_row.user_id,
        'full_name', page_row.full_name,
        'phone', page_row.phone,
        'photo_path', page_row.photo_path,
        'is_frequent', page_row.is_frequent
      )
      ORDER BY page_row.is_frequent DESC,
               page_row.last_activity DESC NULLS LAST,
               page_row.full_name
    ),
    '[]'::jsonb
  )
  INTO v_candidates
  FROM (
    SELECT user_id, full_name, phone, photo_path, is_frequent, last_activity
    FROM eligible
    ORDER BY is_frequent DESC, last_activity DESC NULLS LAST, full_name
    LIMIT v_limit OFFSET v_offset
  ) page_row;

  RETURN jsonb_build_object(
    'success', true,
    'candidates', v_candidates,
    'total_count', v_total,
    'limit', v_limit,
    'offset', v_offset
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.private_send_message(
  p_session_token text,
  p_conversation_id uuid,
  p_message_type text,
  p_body text,
  p_media_path text,
  p_media_mime_type text,
  p_client_message_id uuid
)
RETURNS jsonb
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
  JOIN private.private_conversation_members m ON m.conversation_id=c.id
  WHERE c.id=p_conversation_id AND c.conversation_type='direct'
    AND m.user_id<>v_sender AND m.left_at IS NULL
  LIMIT 1;

  IF v_recipient IS NOT NULL THEN
    INSERT INTO private.private_user_authorizations(user_id)
    VALUES(v_recipient) ON CONFLICT(user_id) DO NOTHING;
    SELECT auth_offline_messages INTO v_allow_offline
    FROM private.private_user_authorizations WHERE user_id=v_recipient;
    SELECT EXISTS(
      SELECT 1 FROM private.private_call_presence pr
      WHERE pr.user_id=v_recipient AND pr.last_seen_at > now()-interval '30 seconds'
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

NOTIFY pgrst, 'reload schema';
