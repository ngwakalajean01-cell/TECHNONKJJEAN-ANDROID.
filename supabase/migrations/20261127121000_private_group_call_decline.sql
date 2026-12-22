CREATE OR REPLACE FUNCTION private.private_decline_group_call_impl(p_session_token text,p_call_id uuid)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER SET search_path TO ''
AS $function$
DECLARE v_user_id uuid; v_conversation_id uuid;
BEGIN
 v_user_id:=private.private_session_user_id(p_session_token);
 SELECT conversation_id INTO v_conversation_id FROM private.private_group_calls WHERE id=p_call_id AND status='active';
 IF v_conversation_id IS NULL THEN RAISE EXCEPTION 'Cet appel de groupe n’est plus disponible.'; END IF;
 IF NOT EXISTS(SELECT 1 FROM private.private_conversation_members WHERE conversation_id=v_conversation_id AND user_id=v_user_id AND left_at IS NULL) THEN RAISE EXCEPTION 'Vous ne faites plus partie de ce groupe.'; END IF;
 INSERT INTO private.private_group_call_participants(call_id,user_id,participant_status,joined_at,left_at)
 VALUES(p_call_id,v_user_id,'declined',now(),now())
 ON CONFLICT(call_id,user_id) DO UPDATE SET participant_status='declined',left_at=now();
 RETURN jsonb_build_object('success',true,'call_id',p_call_id,'status','declined');
END;
$function$;
CREATE OR REPLACE FUNCTION public.private_decline_group_call(p_session_token text,p_call_id uuid)
RETURNS jsonb LANGUAGE sql SECURITY DEFINER SET search_path TO ''
AS $function$ SELECT private.private_decline_group_call_impl($1,$2); $function$;
REVOKE ALL ON FUNCTION public.private_decline_group_call(text,uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.private_decline_group_call(text,uuid) TO anon,authenticated,service_role;