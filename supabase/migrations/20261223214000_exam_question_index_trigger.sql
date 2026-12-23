create schema if not exists private;
revoke all on schema private from public, anon, authenticated;

create or replace function private.sync_exam_question_distinct_index()
returns trigger
language plpgsql
security definer
set search_path = public, private
as $$
declare
    v_discipline text;
    v_prompt_key text;
begin
    if tg_op in ('UPDATE', 'DELETE') and old.content_type = 'exam_question' then
        v_discipline := coalesce(nullif(old.description::jsonb->>'category', ''), 'Culture générale');
        v_prompt_key := regexp_replace(
            lower(trim(coalesce(old.description::jsonb->>'question', old.description::jsonb->>'prompt', ''))),
            '\s*\(exercice\s+[0-9]+\)\.?\s*$',
            '', 'i'
        );
        if v_prompt_key <> '' then
            delete from public.exam_question_distinct_index
            where discipline = v_discipline
              and prompt_key = v_prompt_key
              and content_id = old.id;

            insert into public.exam_question_distinct_index (discipline, prompt_key, content_id)
            select
                coalesce(nullif(c.description::jsonb->>'category', ''), 'Culture générale'),
                regexp_replace(
                    lower(trim(coalesce(c.description::jsonb->>'question', c.description::jsonb->>'prompt', ''))),
                    '\s*\(exercice\s+[0-9]+\)\.?\s*$',
                    '', 'i'
                ),
                c.id
            from public.content c
            where c.content_type = 'exam_question'
              and c.is_published = true
              and c.id <> old.id
              and coalesce(nullif(c.description::jsonb->>'category', ''), 'Culture générale') = v_discipline
              and regexp_replace(
                    lower(trim(coalesce(c.description::jsonb->>'question', c.description::jsonb->>'prompt', ''))),
                    '\s*\(exercice\s+[0-9]+\)\.?\s*$',
                    '', 'i'
                  ) = v_prompt_key
            order by c.id asc
            limit 1
            on conflict (discipline, prompt_key) do nothing;
        end if;
    end if;

    if tg_op in ('INSERT', 'UPDATE') and new.content_type = 'exam_question' and new.is_published = true then
        v_discipline := coalesce(nullif(new.description::jsonb->>'category', ''), 'Culture générale');
        v_prompt_key := regexp_replace(
            lower(trim(coalesce(new.description::jsonb->>'question', new.description::jsonb->>'prompt', ''))),
            '\s*\(exercice\s+[0-9]+\)\.?\s*$',
            '', 'i'
        );
        if v_prompt_key <> '' then
            insert into public.exam_question_distinct_index (discipline, prompt_key, content_id)
            values (v_discipline, v_prompt_key, new.id)
            on conflict (discipline, prompt_key) do nothing;
        end if;
    end if;

    if tg_op = 'DELETE' then
        return old;
    end if;
    return new;
end;
$$;

revoke all on function private.sync_exam_question_distinct_index() from public, anon, authenticated;

drop trigger if exists trg_sync_exam_question_distinct_index on public.content;
create trigger trg_sync_exam_question_distinct_index
after insert or update or delete on public.content
for each row execute function private.sync_exam_question_distinct_index();
