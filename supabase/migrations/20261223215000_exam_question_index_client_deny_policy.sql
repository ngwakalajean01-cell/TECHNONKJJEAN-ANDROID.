drop policy if exists exam_question_distinct_index_deny_client on public.exam_question_distinct_index;
create policy exam_question_distinct_index_deny_client
on public.exam_question_distinct_index
for all
to anon, authenticated
using (false)
with check (false);