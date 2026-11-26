
CREATE OR REPLACE FUNCTION private.private_get_direct_ephemeral_impl(
  p_session_token text, p_conversation_id uuid
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user_id uuid;
  v_seconds integer := 0;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);
  IF v_user_id IS NULL THEN RAISE EXCEPTION 'Session invalide ou expirée.'; END IF;
  IF NOT EXISTS (
    SELECT 1 FROM private.private_conversations c
    JOIN private.private_conversation_members m ON m.conversation_id = c.id
    WHERE c.id = p_conversation_id AND c.conversation_type = 'direct'
      AND m.user_id = v_user_id AND m.left_at IS NULL
  ) THEN RAISE EXCEPTION 'Cette conversation privée est introuvable.'; END IF;

  SELECT coalesce(s.disappearing_seconds, 0)
    INTO v_seconds
  FROM private.private_direct_conversation_settings s
  WHERE s.conversation_id = p_conversation_id;

  RETURN jsonb_build_object('success', true, 'disappearing_seconds', coalesce(v_seconds, 0));
END;
$function$;

CREATE OR REPLACE FUNCTION public.private_get_direct_ephemeral(
  p_session_token text, p_conversation_id uuid
) RETURNS jsonb
LANGUAGE sql
SECURITY DEFINER
SET search_path TO ''
AS $function$
  SELECT private.private_get_direct_ephemeral_impl(p_session_token, p_conversation_id);
$function$;

GRANT EXECUTE ON FUNCTION public.private_get_direct_ephemeral(text, uuid) TO anon, authenticated;
