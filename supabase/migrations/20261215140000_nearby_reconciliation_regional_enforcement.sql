-- Nearby/offline idempotency and regional compliance enforcement.
-- Hosted Supabase project fcjgbbmfqdkucfpqjxae is in ap-northeast-2 (Seoul).

-- Same sender/local_id may be retried, but never with a different payload.
create or replace function public.send_message(
  p_chat_id text, p_content text default '', p_type text default 'text',
  p_media_url text default null, p_reply_to text default null,
  p_local_id text default null, p_metadata jsonb default '{}'::jsonb
) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  v_uid uuid := auth.uid();
  v_chat public.chats%rowtype;
  v_old public.messages%rowtype;
  v_id uuid;
  v_content text := coalesce(p_content, '');
  v_type text := coalesce(nullif(trim(p_type), ''), 'text');
begin
  if v_uid is null or not gaga_private.session_active() then
    raise exception 'Active session required' using errcode = '28000';
  end if;
  if p_chat_id is null or length(trim(p_chat_id)) = 0 or length(v_content) > 4096 or length(v_type) > 40 then
    raise exception 'Invalid message payload' using errcode = '22023';
  end if;
  if length(btrim(v_content)) = 0 and nullif(trim(coalesce(p_media_url,'')), '') is null then
    raise exception 'Message must contain text or media' using errcode = '22023';
  end if;
  select * into v_chat from public.chats c where c.id = p_chat_id;
  if not found or not (v_uid::text = any(coalesce(v_chat.participants, '{}'::text[]))) then
    raise exception 'Conversation membership required' using errcode = '42501';
  end if;
  if not gaga_private.regional_chat_allowed(p_chat_id, v_uid) then
    raise exception 'Regional transfer policy blocks this conversation' using errcode = '42501';
  end if;
  if v_chat.type = 'direct' and exists (
    select 1 from public.blocked_users b
    where (b.blocker_id = v_uid and b.blocked_id::text = any(coalesce(v_chat.participants, '{}'::text[])))
       or (b.blocked_id = v_uid and b.blocker_id::text = any(coalesce(v_chat.participants, '{}'::text[])))
  ) then raise exception 'Messaging is unavailable' using errcode = '42501'; end if;
  if nullif(trim(coalesce(p_local_id,'')), '') is not null then
    select * into v_old from public.messages m
     where m.sender_id = v_uid and m.local_id = p_local_id limit 1;
    if found then
      if v_old.chat_id <> p_chat_id or coalesce(v_old.type,'') <> v_type
         or v_old.content is distinct from v_content or v_old.media_url is distinct from p_media_url
         or v_old.reply_to is distinct from p_reply_to
         or coalesce(v_old.metadata,'{}'::jsonb) is distinct from coalesce(p_metadata,'{}'::jsonb) then
        raise exception 'Message idempotency key reused with different payload' using errcode = '23505';
      end if;
      return v_old.id;
    end if;
  end if;
  insert into public.messages(chat_id,sender_id,content,type,media_url,reply_to,local_id,
    delivery_status,retry_count,metadata,created_at,updated_at)
  values(p_chat_id,v_uid,left(v_content,4096),v_type,p_media_url,p_reply_to,
    nullif(trim(coalesce(p_local_id,'')), ''),'sent',0,coalesce(p_metadata,'{}'::jsonb),now(),now())
  returning id into v_id;
  update public.chats set last_message=left(v_content,4096),
    last_message_sender_id=v_uid::text,updated_at=now(),unread_count=coalesce(unread_count,0)+1
  where id=p_chat_id;
  return v_id;
exception when unique_violation then
  if nullif(trim(coalesce(p_local_id,'')), '') is not null then
    select * into v_old from public.messages m where m.sender_id=v_uid and m.local_id=p_local_id limit 1;
    if found and v_old.chat_id=p_chat_id and coalesce(v_old.type,'')=v_type
       and v_old.content is not distinct from v_content and v_old.media_url is not distinct from p_media_url
       and v_old.reply_to is not distinct from p_reply_to
       and coalesce(v_old.metadata,'{}'::jsonb) is not distinct from coalesce(p_metadata,'{}'::jsonb) then
      return v_old.id;
    end if;
  end if;
  raise;
end; $$;
revoke all on function public.send_message(text,text,text,text,text,text,jsonb) from public,anon;
grant execute on function public.send_message(text,text,text,text,text,text,jsonb) to authenticated;

create schema if not exists gaga_private;
create table if not exists gaga_private.regional_compliance_policies (
  region_code text primary key,
  deployment_region text not null,
  data_residency_region text not null,
  storage_region text not null,
  permitted_transfer_regions text[] not null default '{}',
  cross_border_transfers_allowed boolean not null default false,
  message_retention_days integer check(message_retention_days is null or message_retention_days>0),
  media_retention_days integer check(media_retention_days is null or media_retention_days>0),
  push_provider text,
  policy_version bigint not null check(policy_version>0),
  signing_key_id text not null,
  policy_signature text not null,
  signature_verified boolean not null default false,
  status text not null default 'DRAFT' check(status in ('DRAFT','ACTIVE','REVOKED')),
  issued_at timestamptz not null,
  expires_at timestamptz not null,
  updated_at timestamptz not null default now(),
  check(expires_at>issued_at)
);
create table if not exists gaga_private.user_region_assignments (
  user_id uuid primary key references auth.users(id) on delete cascade,
  region_code text not null references gaga_private.regional_compliance_policies(region_code),
  assignment_source text not null default 'operator',
  updated_at timestamptz not null default now()
);
create table if not exists gaga_private.regional_deployment_registry (
  singleton boolean primary key default true check(singleton),
  deployment_region text not null,
  updated_at timestamptz not null default now()
);
insert into gaga_private.regional_deployment_registry(singleton,deployment_region)
values(true,'ap-northeast-2') on conflict(singleton) do update set deployment_region=excluded.deployment_region;
alter table gaga_private.regional_compliance_policies enable row level security;
alter table gaga_private.user_region_assignments enable row level security;
alter table gaga_private.regional_deployment_registry enable row level security;
revoke all on schema gaga_private from public,anon,authenticated;
grant usage on schema gaga_private to authenticated,service_role;
revoke all on all tables in schema gaga_private from public,anon,authenticated;
grant all on all tables in schema gaga_private to service_role;

-- Assigned users require an active, verified policy; unassigned legacy users retain current behavior.
create or replace function gaga_private.regional_user_policy_valid(p_user uuid)
returns boolean language plpgsql stable security definer set search_path='' as $$
declare r text; p gaga_private.regional_compliance_policies%rowtype; d text;
begin
  if p_user is null then return false; end if;
  select region_code into r from gaga_private.user_region_assignments where user_id=p_user;
  if r is null then return true; end if;
  select * into p from gaga_private.regional_compliance_policies where region_code=r;
  select deployment_region into d from gaga_private.regional_deployment_registry where singleton=true;
  if p.region_code is null or p.status<>'ACTIVE' or not p.signature_verified
     or p.expires_at<=now() or p.issued_at>now() or p.deployment_region<>d then return false; end if;
  if p.data_residency_region<>d or p.storage_region<>d then
    if not p.cross_border_transfers_allowed or not (d=any(p.permitted_transfer_regions)) then return false; end if;
  end if;
  return true;
end; $$;
revoke all on function gaga_private.regional_user_policy_valid(uuid) from public,anon,authenticated;

create or replace function gaga_private.regional_current_user_allowed()
returns boolean language sql stable security definer set search_path='' as $$
  select auth.uid() is not null and gaga_private.session_active()
    and gaga_private.regional_user_policy_valid(auth.uid());
$$;
revoke all on function gaga_private.regional_current_user_allowed() from public,anon;
grant execute on function gaga_private.regional_current_user_allowed() to authenticated;

create or replace function gaga_private.regional_chat_allowed(p_chat text,p_actor uuid)
returns boolean language plpgsql stable security definer set search_path='' as $$
declare
  members text[]; actor_region text; actor_policy gaga_private.regional_compliance_policies%rowtype;
  member_id uuid; member_region text; member_policy gaga_private.regional_compliance_policies%rowtype;
  deployment text;
begin
  if p_actor is null or p_actor<>auth.uid() or not gaga_private.session_active() then return false; end if;
  select participants into members from public.chats where id=p_chat;
  if members is null or not (p_actor::text=any(members)) then return false; end if;
  select region_code into actor_region from gaga_private.user_region_assignments where user_id=p_actor;
  if actor_region is null then
    return not exists(select 1 from unnest(members) m join gaga_private.user_region_assignments a on a.user_id::text=m);
  end if;
  select deployment_region into deployment from gaga_private.regional_deployment_registry where singleton=true;
  select * into actor_policy from gaga_private.regional_compliance_policies where region_code=actor_region;
  if not found or not gaga_private.regional_user_policy_valid(p_actor) then return false; end if;
  for member_id in select distinct m::uuid from unnest(members) m
    where m ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
  loop
    select region_code into member_region from gaga_private.user_region_assignments where user_id=member_id;
    if member_region is null then return false; end if;
    select * into member_policy from gaga_private.regional_compliance_policies where region_code=member_region;
    if not found or not gaga_private.regional_user_policy_valid(member_id) then return false; end if;
    if member_region<>actor_region and (
      not actor_policy.cross_border_transfers_allowed or not (member_region=any(actor_policy.permitted_transfer_regions))
      or not member_policy.cross_border_transfers_allowed or not (actor_region=any(member_policy.permitted_transfer_regions))
    ) then return false; end if;
    if member_policy.data_residency_region<>deployment and (
      not member_policy.cross_border_transfers_allowed or not (deployment=any(member_policy.permitted_transfer_regions))
    ) then return false; end if;
  end loop;
  return true;
end; $$;
revoke all on function gaga_private.regional_chat_allowed(text,uuid) from public,anon;
grant execute on function gaga_private.regional_chat_allowed(text,uuid) to authenticated;

-- Restrictive policies are ANDed with existing membership/ownership policies.
drop policy if exists messages_regional_select_guard on public.messages;
create policy messages_regional_select_guard on public.messages as restrictive for select to authenticated
  using(gaga_private.regional_chat_allowed(chat_id,(select auth.uid())));
drop policy if exists messages_regional_insert_guard on public.messages;
create policy messages_regional_insert_guard on public.messages as restrictive for insert to authenticated
  with check(gaga_private.regional_chat_allowed(chat_id,(select auth.uid())));
drop policy if exists messages_regional_update_guard on public.messages;
create policy messages_regional_update_guard on public.messages as restrictive for update to authenticated
  using(gaga_private.regional_chat_allowed(chat_id,(select auth.uid())))
  with check(gaga_private.regional_chat_allowed(chat_id,(select auth.uid())));

-- Add policy retention to the existing scheduled disappearing-message cleanup.
alter table public.messages add column if not exists expires_at timestamptz;
create index if not exists idx_messages_expires_at on public.messages(expires_at) where expires_at is not null;
create or replace function gaga_private.apply_regional_message_retention()
returns trigger language plpgsql security definer set search_path='' as $$
declare r text; p gaga_private.regional_compliance_policies%rowtype; days integer; deadline timestamptz;
begin
  select region_code into r from gaga_private.user_region_assignments where user_id=new.sender_id;
  if r is null then return new; end if;
  select * into p from gaga_private.regional_compliance_policies where region_code=r;
  if not found or p.status<>'ACTIVE' or not p.signature_verified or p.expires_at<=now() then
    raise exception 'Regional compliance policy is not active' using errcode='42501';
  end if;
  days := case when new.media_url is not null or coalesce(array_length(new.media_urls,1),0)>0
    then p.media_retention_days else p.message_retention_days end;
  if days is not null then
    deadline := coalesce(new.created_at,now())+make_interval(days=>days);
    new.expires_at := least(coalesce(new.expires_at,deadline),deadline);
  end if;
  return new;
end; $$;
revoke all on function gaga_private.apply_regional_message_retention() from public,anon,authenticated;
drop trigger if exists trg_messages_regional_retention on public.messages;
create trigger trg_messages_regional_retention before insert on public.messages
  for each row execute function gaga_private.apply_regional_message_retention();

create or replace function public.cleanup_disappearing_messages()
returns integer language plpgsql security definer set search_path='' as $$
declare n integer;
begin
  update public.messages set destroyed=true,content='',media_url=null,media_urls='{}',
    poll_data=null,transfer_data=null,contact_card=null,updated_at=now()
  where destroyed=false and (
    (disappearing_timer>0 and read_at is not null and read_at+make_interval(secs=>disappearing_timer)<now())
    or (expires_at is not null and expires_at<=now())
  );
  get diagnostics n=row_count; return n;
end; $$;
revoke all on function public.cleanup_disappearing_messages() from public,anon,authenticated;
grant execute on function public.cleanup_disappearing_messages() to service_role;
do $$ begin
  if not exists (select 1 from cron.job where jobname='gaga_cleanup_disappearing_messages') then
    perform cron.schedule('gaga_cleanup_disappearing_messages','*/5 * * * *',
      'select public.cleanup_disappearing_messages();');
  end if;
end $$;

-- Chat-media object reads also validate the policy of every chat participant.
create or replace function gaga_private.can_read_chat_media(p_bucket text,p_name text)
returns boolean language sql stable security definer set search_path='' as $$
  with path_info as (
    select '/object/public/'||p_bucket||'/'||p_name as suffix,
      case when split_part(p_name,'/',1) ~* '^[0-9a-f-]{36}$' then split_part(p_name,'/',1)
        when split_part(p_name,'/',1)='messages' and split_part(p_name,'/',2) ~* '^[0-9a-f-]{36}$'
        then split_part(p_name,'/',2) else null end as path_owner
  )
  select auth.uid() is not null and gaga_private.regional_current_user_allowed()
    and p_bucket in ('chat-media','voice-messages') and (
      (select path_owner=auth.uid()::text from path_info)
      or exists(select 1 from public.messages m join public.chats c on c.id=m.chat_id
        cross join path_info p where auth.uid()::text=any(coalesce(c.participants,'{}'::text[]))
          and gaga_private.regional_chat_allowed(m.chat_id,auth.uid())
          and p.path_owner=m.sender_id::text and coalesce(m.destroyed,false)=false
          and (right(coalesce(m.media_url,''),length(p.suffix))=p.suffix
            or exists(select 1 from unnest(coalesce(m.media_urls,'{}'::text[])) u
              where right(coalesce(u,''),length(p.suffix))=p.suffix)
            or right(coalesce(m.metadata->>'thumbnail',''),length(p.suffix))=p.suffix))
    );
$$;

-- Storage access and push provider are constrained by the same signed policy.
drop policy if exists storage_regional_policy_guard on storage.objects;
create policy storage_regional_policy_guard on storage.objects as restrictive for all to authenticated
  using(gaga_private.regional_current_user_allowed())
  with check(gaga_private.regional_current_user_allowed());

create or replace function gaga_private.regional_push_allowed(p_user uuid,p_provider text)
returns boolean language plpgsql stable security definer set search_path='' as $$
declare r text; p gaga_private.regional_compliance_policies%rowtype;
begin
  select region_code into r from gaga_private.user_region_assignments where user_id=p_user;
  if r is null then return true; end if;
  select * into p from gaga_private.regional_compliance_policies where region_code=r;
  return found and gaga_private.regional_user_policy_valid(p_user)
    and p.status='ACTIVE' and p.signature_verified and p.expires_at>now()
    and upper(coalesce(p.push_provider,''))=upper(p_provider);
end; $$;
revoke all on function gaga_private.regional_push_allowed(uuid,text) from public,anon,authenticated;
grant execute on function gaga_private.regional_push_allowed(uuid,text) to service_role;
create or replace function public.gaga_regional_push_allowed(p_user_id uuid,p_provider text)
returns boolean language sql stable security definer set search_path='' as $$
  select gaga_private.regional_push_allowed(p_user_id,p_provider);
$$;
revoke all on function public.gaga_regional_push_allowed(uuid,text) from public,anon,authenticated;
grant execute on function public.gaga_regional_push_allowed(uuid,text) to service_role;

create or replace function public.gaga_get_regional_policy()
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare uid uuid:=auth.uid(); r text; p gaga_private.regional_compliance_policies%rowtype; d text;
begin
  if uid is null or not gaga_private.session_active() then raise exception 'Active session required' using errcode='28000'; end if;
  select region_code into r from gaga_private.user_region_assignments where user_id=uid;
  if r is null then return jsonb_build_object('status','UNASSIGNED'); end if;
  select * into p from gaga_private.regional_compliance_policies where region_code=r;
  if p.region_code is null then return jsonb_build_object('status','UNCONFIGURED','region_code',r); end if;
  select deployment_region into d from gaga_private.regional_deployment_registry where singleton=true;
  return jsonb_build_object('status',p.status,'region_code',r,'policy_version',p.policy_version,
    'deployment_region',d,'data_residency_region',p.data_residency_region,'storage_region',p.storage_region,
    'permitted_transfer_regions',to_jsonb(p.permitted_transfer_regions),
    'cross_border_transfers_allowed',p.cross_border_transfers_allowed,
    'message_retention_days',p.message_retention_days,'media_retention_days',p.media_retention_days,
    'push_provider',p.push_provider,'signing_key_id',p.signing_key_id,'policy_signature',p.policy_signature,
    'signature_verified',p.signature_verified,'issued_at',extract(epoch from p.issued_at)::bigint,
    'expires_at',extract(epoch from p.expires_at)::bigint,
    'server_enforced',p.status='ACTIVE' and p.signature_verified and p.expires_at>now() and p.deployment_region=d);
end; $$;
revoke all on function public.gaga_get_regional_policy() from public,anon;
grant execute on function public.gaga_get_regional_policy() to authenticated;
