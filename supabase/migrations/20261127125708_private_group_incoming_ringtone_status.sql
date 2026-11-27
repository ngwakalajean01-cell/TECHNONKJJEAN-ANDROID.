-- Per-device ringing state for incoming group audio calls.
-- A recipient keeps ringing until they join/decline or the caller ends the call.
CREATE OR REPLACE FUNCTION private.private_get_incoming_group_call_status_impl(
  p_session_token text,
  p_call_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user_id uuid;
  v_call_status text;
  v_participant_status text;
  v_conversation_id uuid;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);

  SELECT c.status, c.conversation_id
    INTO v_call_status, v_conversation_id
  FROM private.private_group_calls c
  WHERE c.id = p_call_id;

  IF v_call_status IS NULL OR v_call_status <> 'active' THEN
    RETURN jsonb_build_object(
      'success', true,
      'call_status', coalesce(v_call_status, 'ended'),
      'participant_status', 'ended'
    );
  END IF;

  IF NOT EXISTS (
    SELECT 1
    FROM private.private_conversation_members m
    WHERE m.conversation_id = v_conversation_id
      AND m.user_id = v_user_id
      AND m.left_at IS NULL
  ) THEN
    RETURN jsonb_build_object(
      'success', true,
      'call_status', 'ended',
      'participant_status', 'left'
    );
  END IF;

  SELECT p.participant_status
    INTO v_participant_status
  FROM private.private_group_call_participants p
  WHERE p.call_id = p_call_id
    AND p.user_id = v_user_id;

  RETURN jsonb_build_object(
    'success', true,
    'call_status', v_call_status,
    'participant_status', coalesce(v_participant_status, 'ringing')
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.private_get_incoming_group_call_status(
  p_session_token text,
  p_call_id uuid
)
RETURNS jsonb
LANGUAGE sql
SECURITY DEFINER
SET search_path TO ''
AS $function$
  SELECT private.private_get_incoming_group_call_status_impl($1, $2);
$function$;

REVOKE ALL ON FUNCTION public.private_get_incoming_group_call_status(text, uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.private_get_incoming_group_call_status(text, uuid) TO anon, authenticated, service_role;
