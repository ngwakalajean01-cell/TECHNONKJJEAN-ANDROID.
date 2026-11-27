create table if not exists private.private_statuses (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  status_kind text not null check (status_kind in ('text','photo')),
  text_content text not null default '',
  background_color text not null default '#128C4A',
  font_style text not null default 'classic',
  media_path text,
  media_type text,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '24 hours'),
  constraint private_status_content_check check (
    (status_kind='text' and length(btrim(text_content)) between 1 and 700 and media_path is null)
    or (status_kind='photo' and media_path is not null and media_type in ('image/jpeg','image/png','image/webp'))
  )
);
create index if not exists private_statuses_user_expiry_idx on private.private_statuses(user_id, expires_at desc);
create table if not exists private.private_status_views (
  status_id uuid not null references private.private_statuses(id) on delete cascade,
  viewer_user_id uuid not null references public.profiles(id) on delete cascade,
  viewed_at timestamptz not null default now(),
  primary key(status_id, viewer_user_id)
);
alter table private.private_statuses enable row level security;
alter table private.private_status_views enable row level security;

create or replace function private.private_status_publish(
 p_session_token text, p_status_kind text, p_text_content text default '',
 p_background_color text default '#128C4A', p_font_style text default 'classic',
 p_media_path text default null, p_media_type text default null
) returns jsonb language plpgsql security definer set search_path to '' as $$
declare v_user uuid; v_id uuid;
begin
 v_user := private.private_session_user_id(p_session_token);
 if p_status_kind not in ('text','photo') then raise exception 'Type de statut invalide.'; end if;
 if p_font_style not in ('classic','bold','italic') then raise exception 'Style de police invalide.'; end if;
 if coalesce(p_background_color,'') !~ '^#[0-9A-Fa-f]{6}$' then raise exception 'Couleur de fond invalide.'; end if;
 if p_status_kind='text' and (length(btrim(coalesce(p_text_content,'')))<1 or length(p_text_content)>700) then
   raise exception 'Le texte du statut doit contenir entre 1 et 700 caractères.';
 end if;
 if p_status_kind='photo' and (coalesce(p_media_path,'') !~ ('^' || v_user::text || '/[0-9a-f-]{36}\.(jpg|png|webp)$') or p_media_type not in ('image/jpeg','image/png','image/webp')) then
   raise exception 'Fichier photo invalide.';
 end if;
 insert into private.private_statuses(user_id,status_kind,text_content,background_color,font_style,media_path,media_type,expires_at)
 values(v_user,p_status_kind,coalesce(p_text_content,''),coalesce(p_background_color,'#128C4A'),coalesce(p_font_style,'classic'),p_media_path,p_media_type,now()+interval '24 hours')
 returning id into v_id;
 return jsonb_build_object('success',true,'status_id',v_id,'expires_in_hours',24);
end $$;

create or replace function private.private_status_list(p_session_token text) returns jsonb
language plpgsql security definer set search_path to '' as $$
declare v_user uuid; v_rows jsonb;
begin
 v_user := private.private_session_user_id(p_session_token);
 select coalesce(jsonb_agg(jsonb_build_object(
   'id',s.id,'user_id',s.user_id,'author_name',coalesce(p.full_name,'Contact'),
   'photo_path',p.photo_path,'status_kind',s.status_kind,'text_content',s.text_content,
   'background_color',s.background_color,'font_style',s.font_style,'media_path',s.media_path,
   'media_type',s.media_type,'created_at',s.created_at,'expires_at',s.expires_at,
   'viewed',exists(select 1 from private.private_status_views sv where sv.status_id=s.id and sv.viewer_user_id=v_user)
 ) order by s.created_at desc),'[]'::jsonb) into v_rows
 from private.private_statuses s join public.profiles p on p.id=s.user_id
 where s.expires_at>now()
 and (s.user_id=v_user or exists(
   select 1 from private.private_contacts pc where pc.status='accepted'
   and ((pc.owner_user_id=v_user and pc.contact_user_id=s.user_id)
     or (pc.contact_user_id=v_user and pc.owner_user_id=s.user_id))
 ))
 and not exists(select 1 from private.private_user_blocks b
   where (b.blocker_user_id=v_user and b.blocked_user_id=s.user_id)
      or (b.blocker_user_id=s.user_id and b.blocked_user_id=v_user));
 return jsonb_build_object('success',true,'statuses',v_rows);
end $$;

create or replace function private.private_status_mark_viewed(p_session_token text,p_status_id uuid) returns jsonb
language plpgsql security definer set search_path to '' as $$
declare v_user uuid; v_owner uuid;
begin
 v_user:=private.private_session_user_id(p_session_token);
 select user_id into v_owner from private.private_statuses where id=p_status_id and expires_at>now();
 if v_owner is null then return jsonb_build_object('success',false,'message','Statut introuvable ou expiré.'); end if;
 if v_owner<>v_user and (
   not exists(select 1 from private.private_contacts pc where pc.status='accepted'
     and ((pc.owner_user_id=v_user and pc.contact_user_id=v_owner) or (pc.contact_user_id=v_user and pc.owner_user_id=v_owner)))
   or exists(select 1 from private.private_user_blocks b
     where (b.blocker_user_id=v_user and b.blocked_user_id=v_owner) or (b.blocker_user_id=v_owner and b.blocked_user_id=v_user))
 ) then return jsonb_build_object('success',false,'message','Accès à ce statut refusé.'); end if;
 insert into private.private_status_views(status_id,viewer_user_id) values(p_status_id,v_user)
 on conflict(status_id,viewer_user_id) do update set viewed_at=now();
 return jsonb_build_object('success',true);
end $$;

create or replace function public.private_status_publish(p_session_token text,p_status_kind text,p_text_content text default '',p_background_color text default '#128C4A',p_font_style text default 'classic',p_media_path text default null,p_media_type text default null)
returns jsonb language sql security definer set search_path to '' as $$ select private.private_status_publish($1,$2,$3,$4,$5,$6,$7); $$;
create or replace function public.private_status_list(p_session_token text)
returns jsonb language sql security definer set search_path to '' as $$ select private.private_status_list($1); $$;
create or replace function public.private_status_mark_viewed(p_session_token text,p_status_id uuid)
returns jsonb language sql security definer set search_path to '' as $$ select private.private_status_mark_viewed($1,$2); $$;
create or replace function public.private_status_current_user(p_session_token text)
returns jsonb language plpgsql security definer set search_path to '' as $$
declare v_user uuid;
begin v_user:=private.private_session_user_id(p_session_token); return jsonb_build_object('success',true,'user_id',v_user); end $$;

grant execute on function public.private_status_publish(text,text,text,text,text,text,text) to anon, authenticated;
grant execute on function public.private_status_list(text) to anon, authenticated;
grant execute on function public.private_status_mark_viewed(text,uuid) to anon, authenticated;
revoke all on function public.private_status_publish(text,text,text,text,text,text,text) from public;
revoke all on function public.private_status_list(text) from public;
revoke all on function public.private_status_mark_viewed(text,uuid) from public;
revoke all on function public.private_status_current_user(text) from public;
grant execute on function public.private_status_publish(text,text,text,text,text,text,text) to anon, authenticated;
grant execute on function public.private_status_list(text) to anon, authenticated;
grant execute on function public.private_status_mark_viewed(text,uuid) to anon, authenticated;
grant execute on function public.private_status_current_user(text) to anon, authenticated;
grant execute on function public.private_status_publish(text,text,text,text,text,text,text) to service_role;
grant execute on function public.private_status_list(text) to service_role;
grant execute on function public.private_status_mark_viewed(text,uuid) to service_role;
grant execute on function public.private_status_current_user(text) to service_role;

insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values ('private-status-media','private-status-media',false,8388608,array['image/jpeg','image/png','image/webp'])
on conflict (id) do update set public=false,file_size_limit=8388608,allowed_mime_types=array['image/jpeg','image/png','image/webp'];
