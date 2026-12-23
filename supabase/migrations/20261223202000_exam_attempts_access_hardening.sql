revoke all on table public.exam_attempts from anon, authenticated, service_role;
grant select, insert on table public.exam_attempts to service_role;
create policy exam_attempts_deny_direct_access
    on public.exam_attempts
    for all
    to anon, authenticated
    using (false)
    with check (false);
