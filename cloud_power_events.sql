-- Apply after cloud.sql. Existing status, command and pairing RPCs stay compatible.
begin;
create table if not exists pulse_private.power_events (
  device bytea not null references pulse_private.devices(id) on delete cascade,
  seq bigint generated always as identity,
  event_id uuid not null,
  kind text not null check (kind in ('boot', 'resume')),
  occurred_ms bigint not null,
  primary key (device, seq),
  unique (device, event_id)
);
alter table pulse_private.power_events enable row level security;
revoke all on pulse_private.power_events from public, anon, authenticated;

create or replace function public.pulse_power_event(
  token text, event_id uuid, kind text, occurred_ms bigint
) returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  ident bytea := sha256(convert_to(token,'UTF8'));
  now_ms bigint := floor(extract(epoch from clock_timestamp()) * 1000);
begin
  if token is null or token !~ '^[A-Za-z0-9+/]{43}=$'
     or event_id is null or kind is null or kind not in ('boot', 'resume')
     or occurred_ms is null then
    raise exception 'invalid event';
  end if;
  -- Serialize same-device writes so that subscribers cannot skip an uncommitted sequence.
  perform 1 from pulse_private.devices where id=ident for update;
  if not found then return '{"result":"unpaired"}'; end if;
  if occurred_ms < now_ms - 86400000 then return '{"result":"expired"}'; end if;
  if occurred_ms > now_ms + 60000 then return '{"result":"clock"}'; end if;
  insert into pulse_private.power_events(device, event_id, kind, occurred_ms)
    values(ident, event_id, kind, occurred_ms)
    on conflict on constraint power_events_device_event_id_key do nothing;
  delete from pulse_private.power_events as e where e.device=ident
    and (e.occurred_ms < now_ms - 86400000 or e.seq < (
      select p.seq from pulse_private.power_events p where p.device=ident
      order by p.seq desc offset 255 limit 1
    ));
  return '{"result":"ok"}';
end $$;

create or replace function public.pulse_power_events(token text, after_event bigint default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  ident bytea := sha256(convert_to(token,'UTF8'));
  now_ms bigint := floor(extract(epoch from clock_timestamp()) * 1000);
begin
  if token is null or token !~ '^[A-Za-z0-9+/]{43}=$' or after_event < 0 then
    raise exception 'invalid request';
  end if;
  if not exists (select 1 from pulse_private.devices where id=ident) then
    return '{"result":"unpaired"}';
  end if;
  if after_event is null then
    return jsonb_build_object('result','ok','since',now_ms,'cursor',
      coalesce((select max(seq) from pulse_private.power_events where device=ident),0));
  end if;
  return jsonb_build_object('result','ok','events',coalesce((
    select jsonb_agg(jsonb_build_object('id',e.seq,'kind',e.kind,'at',e.occurred_ms) order by e.seq)
    from (select p.seq,p.kind,p.occurred_ms from pulse_private.power_events p
      where p.device=ident and p.seq > after_event and p.occurred_ms >= now_ms - 86400000
      order by p.seq limit 32) e
  ),'[]'::jsonb));
end $$;

revoke execute on function public.pulse_power_event(text,uuid,text,bigint) from public, authenticated;
revoke execute on function public.pulse_power_events(text,bigint) from public, authenticated;
grant execute on function public.pulse_power_event(text,uuid,text,bigint) to anon;
grant execute on function public.pulse_power_events(text,bigint) to anon;
notify pgrst, 'reload schema';
commit;
