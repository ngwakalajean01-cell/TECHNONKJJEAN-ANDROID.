create table if not exists public.exam_question_distinct_index (
    discipline text not null,
    prompt_key text not null,
    content_id bigint primary key references public.content(id) on delete cascade,
    unique (discipline, prompt_key)
);
create index if not exists exam_question_distinct_index_discipline_idx
    on public.exam_question_distinct_index (discipline, content_id);
alter table public.exam_question_distinct_index enable row level security;
revoke all on table public.exam_question_distinct_index from public, anon, authenticated;
grant select on table public.exam_question_distinct_index to service_role;

insert into public.exam_question_distinct_index (discipline, prompt_key, content_id)
select distinct on (discipline, prompt_key)
    discipline, prompt_key, id
from (
    select c.id,
        coalesce(nullif(c.description::jsonb->>'category', ''), 'Culture générale') as discipline,
        regexp_replace(
            lower(trim(coalesce(c.description::jsonb->>'question', c.description::jsonb->>'prompt', ''))),
            '\s*\(exercice\s+[0-9]+\)\.?\s*$',
            '', 'i'
        ) as prompt_key
    from public.content c
    where c.content_type = 'exam_question' and c.is_published = true
) q
where prompt_key <> ''
order by discipline, prompt_key, id asc
on conflict (discipline, prompt_key) do nothing;

create or replace function public.exam_distinct_questions(
    p_category text default null,
    p_offset integer default 0,
    p_limit integer default 100
)
returns table(id bigint, title text, description text)
language sql stable security invoker
set search_path = public
as $$
    select c.id, c.title, c.description
    from public.exam_question_distinct_index d
    join public.content c on c.id = d.content_id
    where p_category is null or d.discipline = p_category
    order by c.id asc
    offset greatest(coalesce(p_offset, 0), 0)
    limit least(greatest(coalesce(p_limit, 100), 1), 100);
$$;
revoke all on function public.exam_distinct_questions(text, integer, integer) from public, anon, authenticated;
grant execute on function public.exam_distinct_questions(text, integer, integer) to service_role;
