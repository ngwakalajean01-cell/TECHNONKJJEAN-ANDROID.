CREATE OR REPLACE FUNCTION public.exam_published_domains()
RETURNS TABLE (discipline text, question_count bigint)
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path TO 'public'
AS $function$
    SELECT d.discipline, COUNT(*)::bigint
    FROM public.exam_question_distinct_index AS d
    JOIN public.content AS c ON c.id = d.content_id
    WHERE c.content_type = 'exam_question'
      AND c.is_published IS TRUE
      AND NULLIF(BTRIM(d.discipline), '') IS NOT NULL
    GROUP BY d.discipline
    ORDER BY d.discipline;
$function$;

REVOKE ALL ON FUNCTION public.exam_published_domains() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.exam_published_domains() TO service_role;

CREATE OR REPLACE FUNCTION public.exam_distinct_questions(
    p_category text DEFAULT NULL,
    p_offset integer DEFAULT 0,
    p_limit integer DEFAULT 100
)
RETURNS TABLE(id bigint, title text, description text)
LANGUAGE sql
STABLE
SET search_path TO 'public'
AS $function$
    SELECT c.id, c.title, c.description
    FROM public.exam_question_distinct_index AS d
    JOIN public.content AS c ON c.id = d.content_id
    WHERE (p_category IS NULL OR d.discipline = p_category)
      AND c.content_type = 'exam_question'
      AND c.is_published IS TRUE
    ORDER BY c.id ASC
    OFFSET GREATEST(COALESCE(p_offset, 0), 0)
    LIMIT LEAST(GREATEST(COALESCE(p_limit, 100), 1), 1000);
$function$;
