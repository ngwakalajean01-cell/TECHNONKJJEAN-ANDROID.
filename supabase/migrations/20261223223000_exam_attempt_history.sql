create table if not exists public.exam_attempts (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles(id) on delete cascade,
    discipline text not null default 'Tous les domaines',
    score integer not null check (score >= 0),
    total integer not null check (total > 0 and score <= total),
    score_percent integer not null check (score_percent between 0 and 100),
    responses jsonb not null default '[]'::jsonb check (jsonb_typeof(responses) = 'array'),
    created_at timestamptz not null default now()
);

create index if not exists exam_attempts_user_created_idx
    on public.exam_attempts (user_id, created_at desc);

alter table public.exam_attempts enable row level security;
revoke all on table public.exam_attempts from anon, authenticated;
grant select, insert on table public.exam_attempts to service_role;
