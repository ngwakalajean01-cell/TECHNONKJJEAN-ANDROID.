CREATE OR REPLACE FUNCTION public.get_client_service_requests(p_session_token text)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
    v_user_id uuid;
    v_requests json;
BEGIN
    IF p_session_token IS NULL OR pg_catalog.btrim(p_session_token) = '' THEN
        RETURN pg_catalog.json_build_object('success', false, 'message', 'Session client invalide.');
    END IF;

    SELECT s.user_id
      INTO v_user_id
      FROM public.client_sessions AS s
     WHERE s.token_hash = pg_catalog.encode(extensions.digest(p_session_token, 'sha256'), 'hex')
       AND s.revoked_at IS NULL
       AND s.expires_at > pg_catalog.now()
     LIMIT 1;

    IF v_user_id IS NULL THEN
        RETURN pg_catalog.json_build_object('success', false, 'message', 'Session expirée ou invalide.');
    END IF;

    SELECT COALESCE(
        pg_catalog.json_agg(
            pg_catalog.json_build_object(
                'id', r.id,
                'service_number', r.service_number,
                'service_title', r.service_title,
                'request_title', r.request_title,
                'request_description', r.request_description,
                'status', r.status,
                'admin_notes', r.admin_notes,
                'payment_status', r.payment_status,
                'submitted_at', r.submitted_at,
                'published_at', r.published_at,
                'files', (
                    SELECT COALESCE(
                        pg_catalog.json_agg(
                            pg_catalog.json_build_object(
                                'file_id', f.id,
                                'file_name', f.file_name,
                                'mime_type', f.mime_type,
                                'file_size', f.file_size,
                                'uploaded_at', f.uploaded_at
                            )
                            ORDER BY f.uploaded_at
                        ),
                        '[]'::json
                    )
                    FROM public.service_request_files AS f
                    WHERE f.request_id = r.id
                )
            )
            ORDER BY r.submitted_at DESC
        ),
        '[]'::json
    )
      INTO v_requests
      FROM (
          SELECT id, service_number, service_title, request_title,
                 request_description, status, admin_notes, payment_status,
                 submitted_at, published_at
            FROM public.service_requests
           WHERE user_id = v_user_id
           ORDER BY submitted_at DESC
           LIMIT 50
      ) AS r;

    RETURN pg_catalog.json_build_object('success', true, 'requests', v_requests);
END;
$function$;
