CREATE TABLE IF NOT EXISTS private.private_call_history_hidden (
  user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  call_kind text NOT NULL CHECK (call_kind IN ('direct','group')),
  call_id uuid NOT NULL,
  hidden_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, call_kind, call_id)
);
ALTER TABLE private.private_call_history_hidden ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE private.private_call_history_hidden FROM PUBLIC, anon, authenticated;

CREATE OR REPLACE FUNCTION private.private_call_history_impl(
  p_session_token text,
  p_search text DEFAULT '',
  p_limit integer DEFAULT 100
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user uuid;
  v_rows jsonb;
BEGIN
  v_user := private.private_session_user_id(p_session_token);
  WITH direct_rows AS (
    SELECT
      c.id AS call_id,
      'direct'::text AS call_kind,
      CASE WHEN c.caller_user_id = v_user THEN c.callee_user_id ELSE c.caller_user_id END AS other_user_id,
      COALESCE(p.full_name, 'Contact privé') AS other_name,
      COALESCE(p.phone, '') AS other_phone,
      p.photo_path,
      c.call_type,
      c.status,
      CASE WHEN c.callee_user_id = v_user THEN 'incoming' ELSE 'outgoing' END AS direction,
      c.created_at,
      c.ended_at,
      NULL::uuid AS conversation_id,
      NULL::text AS group_title,
      0::integer AS participant_count,
      count(*) OVER (
        PARTITION BY
          CASE WHEN c.caller_user_id = v_user THEN c.callee_user_id ELSE c.caller_user_id END,
          c.call_type,
          CASE WHEN c.callee_user_id = v_user THEN 'incoming' ELSE 'outgoing' END
      )::integer AS group_count
    FROM private.private_calls c
    JOIN public.profiles p
      ON p.id = CASE WHEN c.caller_user_id = v_user THEN c.callee_user_id ELSE c.caller_user_id END
    WHERE (c.caller_user_id = v_user OR c.callee_user_id = v_user)
      AND NOT EXISTS (
        SELECT 1 FROM private.private_call_history_hidden h
        WHERE h.user_id = v_user AND h.call_kind = 'direct' AND h.call_id = c.id
      )
  ),
  group_rows AS (
    SELECT
      gc.id AS call_id,
      'group'::text AS call_kind,
      NULL::uuid AS other_user_id,
      COALESCE(NULLIF(pc.title, ''), 'Groupe privé') AS other_name,
      ''::text AS other_phone,
      NULL::text AS photo_path,
      'audio'::text AS call_type,
      gc.status,
      CASE WHEN gc.created_by = v_user THEN 'outgoing' ELSE 'incoming' END AS direction,
      gc.created_at,
      gc.ended_at,
      gc.conversation_id,
      COALESCE(NULLIF(pc.title, ''), 'Groupe privé') AS group_title,
      (
        SELECT count(*)::integer
        FROM private.private_group_call_participants gp
        WHERE gp.call_id = gc.id AND gp.participant_status IN ('joined','left')
      ) AS participant_count,
      count(*) OVER (
        PARTITION BY gc.conversation_id,
          CASE WHEN gc.created_by = v_user THEN 'outgoing' ELSE 'incoming' END
      )::integer AS group_count
    FROM private.private_group_calls gc
    JOIN private.private_conversations pc ON pc.id = gc.conversation_id
    WHERE (
      gc.created_by = v_user
      OR EXISTS (
        SELECT 1 FROM private.private_group_call_participants gp
        WHERE gp.call_id = gc.id AND gp.user_id = v_user
      )
    )
      AND NOT EXISTS (
        SELECT 1 FROM private.private_call_history_hidden h
        WHERE h.user_id = v_user AND h.call_kind = 'group' AND h.call_id = gc.id
      )
  ),
  all_rows AS (
    SELECT * FROM direct_rows
    UNION ALL
    SELECT * FROM group_rows
  ),
  filtered AS (
    SELECT *
    FROM all_rows
    WHERE COALESCE(p_search, '') = ''
      OR other_name ILIKE '%' || left(p_search, 100) || '%'
      OR other_phone ILIKE '%' || left(p_search, 100) || '%'
  )
  SELECT COALESCE(
    jsonb_agg(
      jsonb_build_object(
        'call_id', q.call_id,
        'call_kind', q.call_kind,
        'other_user_id', q.other_user_id,
        'other_name', q.other_name,
        'other_phone', q.other_phone,
        'photo_path', q.photo_path,
        'call_type', q.call_type,
        'status', q.status,
        'direction', q.direction,
        'created_at', q.created_at,
        'ended_at', q.ended_at,
        'conversation_id', q.conversation_id,
        'group_title', q.group_title,
        'participant_count', q.participant_count,
        'group_count', q.group_count
      )
      ORDER BY q.created_at DESC
    ),
    '[]'::jsonb
  )
  INTO v_rows
  FROM (
    SELECT * FROM filtered
    ORDER BY created_at DESC
    LIMIT GREATEST(1, LEAST(COALESCE(p_limit, 100), 200))
  ) q;

  RETURN jsonb_build_object('success', true, 'calls', v_rows);
END;
$function$;

CREATE OR REPLACE FUNCTION private.private_call_history_clear_impl(
  p_session_token text
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_user uuid;
  v_count integer := 0;
  v_added integer := 0;
BEGIN
  v_user := private.private_session_user_id(p_session_token);

  INSERT INTO private.private_call_history_hidden(user_id, call_kind, call_id)
  SELECT v_user, 'direct', c.id
  FROM private.private_calls c
  WHERE (c.caller_user_id = v_user OR c.callee_user_id = v_user)
  ON CONFLICT DO NOTHING;
  GET DIAGNOSTICS v_added = ROW_COUNT;
  v_count := v_count + v_added;

  INSERT INTO private.private_call_history_hidden(user_id, call_kind, call_id)
  SELECT v_user, 'group', gc.id
  FROM private.private_group_calls gc
  WHERE gc.created_by = v_user
     OR EXISTS (
       SELECT 1 FROM private.private_group_call_participants gp
       WHERE gp.call_id = gc.id AND gp.user_id = v_user
     )
  ON CONFLICT DO NOTHING;
  GET DIAGNOSTICS v_added = ROW_COUNT;
  v_count := v_count + v_added;

  RETURN jsonb_build_object('success', true, 'hidden_count', v_count);
END;
$function$;

CREATE OR REPLACE FUNCTION public.private_call_history(
  p_session_token text,
  p_search text DEFAULT '',
  p_limit integer DEFAULT 100
) RETURNS jsonb
LANGUAGE sql
SECURITY DEFINER
SET search_path TO ''
AS $function$
  SELECT private.private_call_history_impl($1, $2, $3);
$function$;

CREATE OR REPLACE FUNCTION public.private_call_history_clear(
  p_session_token text
) RETURNS jsonb
LANGUAGE sql
SECURITY DEFINER
SET search_path TO ''
AS $function$
  SELECT private.private_call_history_clear_impl($1);
$function$;

REVOKE ALL ON FUNCTION public.private_call_history(text,text,integer) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.private_call_history_clear(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.private_call_history(text,text,integer) TO anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.private_call_history_clear(text) TO anon, authenticated, service_role;
