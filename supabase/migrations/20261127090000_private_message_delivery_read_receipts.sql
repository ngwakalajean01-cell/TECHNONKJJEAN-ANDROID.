create table if not exists private.private_message_receipts (
    message_id uuid not null references private.private_messages(id) on delete cascade,
    recipient_user_id uuid not null references public.profiles(id) on delete cascade,
    delivered_at timestamptz,
    read_at timestamptz,
    primary key (message_id, recipient_user_id)
);
create index if not exists private_message_receipts_recipient_idx on private.private_message_receipts(recipient_user_id, message_id);
alter table private.private_message_receipts enable row level security;
revoke all on table private.private_message_receipts from public, anon, authenticated;
create or replace function private.private_create_message_receipts()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
    insert into private.private_message_receipts(message_id, recipient_user_id)
    select new.id, m.user_id
    from private.private_conversation_members m
    where m.conversation_id = new.conversation_id
      and m.user_id <> new.sender_user_id
      and m.left_at is null
      and m.joined_at <= new.created_at
    on conflict (message_id, recipient_user_id) do nothing;
    return new;
end;
$$;
drop trigger if exists private_messages_create_receipts on private.private_messages;
create trigger private_messages_create_receipts after insert on private.private_messages
for each row execute function private.private_create_message_receipts();
insert into private.private_message_receipts(message_id, recipient_user_id)
select msg.id, member.user_id
from private.private_messages msg
join private.private_conversation_members member
  on member.conversation_id = msg.conversation_id
 and member.user_id <> msg.sender_user_id
 and member.left_at is null
 and member.joined_at <= msg.created_at
on conflict (message_id, recipient_user_id) do nothing;
create or replace function private.private_get_messages_impl(p_session_token text,p_conversation_id uuid,p_limit integer)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare v_user_id uuid; v_messages jsonb;
begin
    v_user_id := private.private_session_user_id(p_session_token);
    if not exists (select 1 from private.private_conversation_members m
        where m.conversation_id=p_conversation_id and m.user_id=v_user_id and m.left_at is null) then
        raise exception 'Accès à cette discussion privée refusé.';
    end if;
    with visible_messages as (
        select m.id from private.private_messages m
        where m.conversation_id=p_conversation_id and m.deleted_at is null
          and (m.expires_at is null or m.expires_at>now())
          and not exists (select 1 from private.private_message_user_deletions d
              where d.message_id=m.id and d.user_id=v_user_id)
        order by m.created_at desc limit greatest(1,least(coalesce(p_limit,50),100))
    )
    update private.private_message_receipts r
       set delivered_at=coalesce(r.delivered_at,now())
     where r.recipient_user_id=v_user_id and r.message_id in (select id from visible_messages);
    select coalesce(jsonb_agg(to_jsonb(result_row) order by result_row.created_at),'[]'::jsonb)
      into v_messages
    from (
        select m.id,m.sender_user_id,p.full_name as sender_name,p.photo_path as sender_photo_path,
            m.message_type,m.body,m.media_path,m.media_mime_type,m.created_at,m.edited_at,m.deleted_at,m.expires_at,
            coalesce(receipts.recipient_count,0) as recipient_count,
            coalesce(receipts.delivered_count,0) as delivered_count,
            coalesce(receipts.read_count,0) as read_count
        from private.private_messages m
        join public.profiles p on p.id=m.sender_user_id
        left join lateral (
            select count(*) filter (where cm.left_at is null) as recipient_count,
                count(*) filter (where cm.left_at is null and r.delivered_at is not null) as delivered_count,
                count(*) filter (where cm.left_at is null and r.read_at is not null) as read_count
            from private.private_message_receipts r
            join private.private_conversation_members cm
              on cm.conversation_id=m.conversation_id and cm.user_id=r.recipient_user_id
            where r.message_id=m.id
        ) receipts on true
        where m.conversation_id=p_conversation_id and m.deleted_at is null
          and (m.expires_at is null or m.expires_at>now())
          and not exists (select 1 from private.private_message_user_deletions d
              where d.message_id=m.id and d.user_id=v_user_id)
        order by m.created_at desc limit greatest(1,least(coalesce(p_limit,50),100))
    ) result_row;
    return jsonb_build_object('success',true,'messages',v_messages);
end;
$$;
create or replace function private.private_mark_conversation_read_impl(p_session_token text,p_conversation_id uuid)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare v_user_id uuid;
begin
    v_user_id:=private.private_session_user_id(p_session_token);
    update private.private_conversation_members set last_read_at=now()
     where conversation_id=p_conversation_id and user_id=v_user_id and left_at is null;
    if not found then raise exception 'Discussion privée introuvable.'; end if;
    update private.private_message_receipts r
       set delivered_at=coalesce(r.delivered_at,now()),read_at=coalesce(r.read_at,now())
      from private.private_messages m
     where r.message_id=m.id and r.recipient_user_id=v_user_id
       and m.conversation_id=p_conversation_id and m.sender_user_id<>v_user_id
       and m.deleted_at is null and (m.expires_at is null or m.expires_at>now());
    return jsonb_build_object('success',true);
end;
$$;