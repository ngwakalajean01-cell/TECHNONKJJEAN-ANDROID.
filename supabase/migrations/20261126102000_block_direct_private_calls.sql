
CREATE OR REPLACE FUNCTION private.reject_blocked_direct_private_call()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
BEGIN
  IF EXISTS (
    SELECT 1 FROM private.private_user_blocks b
    WHERE (b.blocker_user_id = NEW.caller_user_id AND b.blocked_user_id = NEW.callee_user_id)
       OR (b.blocker_user_id = NEW.callee_user_id AND b.blocked_user_id = NEW.caller_user_id)
  ) THEN
    RAISE EXCEPTION 'Cette personne est bloquée. Les appels privés sont désactivés.';
  END IF;
  RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS trg_reject_blocked_direct_private_call ON private.private_calls;
CREATE TRIGGER trg_reject_blocked_direct_private_call
BEFORE INSERT ON private.private_calls
FOR EACH ROW
EXECUTE FUNCTION private.reject_blocked_direct_private_call();
