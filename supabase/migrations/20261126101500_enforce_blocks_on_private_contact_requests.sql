
CREATE OR REPLACE FUNCTION public.private_add_contact(
  p_session_token text, p_contact_user_id uuid
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE v_user_id uuid;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);
  IF EXISTS (
    SELECT 1 FROM private.private_user_blocks b
    WHERE (b.blocker_user_id = v_user_id AND b.blocked_user_id = p_contact_user_id)
       OR (b.blocker_user_id = p_contact_user_id AND b.blocked_user_id = v_user_id)
  ) THEN RAISE EXCEPTION 'Cette personne est bloquée.'; END IF;
  RETURN private.private_add_contact_impl(p_session_token, p_contact_user_id);
END;
$function$;

CREATE OR REPLACE FUNCTION public.private_accept_contact(
  p_session_token text, p_contact_user_id uuid
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE v_user_id uuid;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);
  IF EXISTS (
    SELECT 1 FROM private.private_user_blocks b
    WHERE (b.blocker_user_id = v_user_id AND b.blocked_user_id = p_contact_user_id)
       OR (b.blocker_user_id = p_contact_user_id AND b.blocked_user_id = v_user_id)
  ) THEN RAISE EXCEPTION 'Cette personne est bloquée.'; END IF;
  RETURN private.private_accept_contact_impl(p_session_token, p_contact_user_id);
END;
$function$;

CREATE OR REPLACE FUNCTION public.private_request_direct_access(
  p_session_token text, p_contact_user_id uuid, p_body text, p_client_request_id uuid
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE v_sender uuid; v_allowed boolean;
BEGIN
  v_sender := private.private_session_user_id(p_session_token);
  IF p_contact_user_id IS NULL OR p_contact_user_id = v_sender THEN
    RAISE EXCEPTION 'Contact invalide.';
  END IF;
  IF EXISTS (
    SELECT 1 FROM private.private_user_blocks b
    WHERE (b.blocker_user_id = v_sender AND b.blocked_user_id = p_contact_user_id)
       OR (b.blocker_user_id = p_contact_user_id AND b.blocked_user_id = v_sender)
  ) THEN RAISE EXCEPTION 'Cette personne est bloquée.'; END IF;

  INSERT INTO private.private_user_authorizations(user_id)
  VALUES(p_contact_user_id) ON CONFLICT(user_id) DO NOTHING;
  SELECT auth_new_members INTO v_allowed
  FROM private.private_user_authorizations WHERE user_id = p_contact_user_id;
  IF NOT coalesce(v_allowed, true) THEN
    RAISE EXCEPTION 'Cette personne n’autorise pas les nouveaux membres à lui écrire.';
  END IF;
  RETURN private.private_request_direct_access_impl(
    p_session_token, p_contact_user_id, p_body, p_client_request_id
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.private_respond_direct_access(
  p_session_token text, p_request_id uuid, p_accept boolean
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user_id uuid;
  v_sender uuid;
  v_recipient uuid;
BEGIN
  v_user_id := private.private_session_user_id(p_session_token);
  SELECT r.sender_user_id, r.recipient_user_id
    INTO v_sender, v_recipient
  FROM private.private_access_requests r
  WHERE r.id = p_request_id
    AND (r.sender_user_id = v_user_id OR r.recipient_user_id = v_user_id)
  LIMIT 1;

  IF p_accept AND v_sender IS NOT NULL AND EXISTS (
    SELECT 1 FROM private.private_user_blocks b
    WHERE (b.blocker_user_id = v_sender AND b.blocked_user_id = v_recipient)
       OR (b.blocker_user_id = v_recipient AND b.blocked_user_id = v_sender)
  ) THEN RAISE EXCEPTION 'Cette personne est bloquée.'; END IF;

  RETURN private.private_respond_direct_access_impl(
    p_session_token, p_request_id, p_accept
  );
END;
$function$;

GRANT EXECUTE ON FUNCTION public.private_add_contact(text, uuid) TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.private_accept_contact(text, uuid) TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.private_request_direct_access(text, uuid, text, uuid) TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.private_respond_direct_access(text, uuid, boolean) TO anon, authenticated;
