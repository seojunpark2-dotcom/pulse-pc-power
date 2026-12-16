create schema if not exists pulse_private;
revoke all on schema pulse_private from public, anon, authenticated;
create table pulse_private.devices (
  id bytea primary key,
  state text not null,
  seen timestamptz not null,
  target text not null,
  relay_seen timestamptz,
  pending text,
  deadline timestamptz,
  last_command text
);
alter table pulse_private.devices enable row level security;
revoke all on pulse_private.devices from public, anon, authenticated;

create or replace function public.pulse(token text, op text, payload text default '')
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  ident bytea := sha256(convert_to(token,'UTF8'));
  d pulse_private.devices%rowtype;
  t timestamptz := clock_timestamp();
  cmd text;
  online boolean;
  relay boolean;
begin
  if token is null or token !~ '^[A-Za-z0-9+/]{43}=$' or payload is null or length(payload)>120 then
    raise exception 'invalid request';
  end if;
  if op = 'online' then
    if payload !~ '^[0-9a-f]{12}$' then raise exception 'invalid target'; end if;
    insert into pulse_private.devices(id,state,seen,target) values(ident,op,t,payload)
      on conflict(id) do update set state=op,seen=t,target=payload;
  end if;
  select * into d from pulse_private.devices where id=ident for update;
  if not found then return '{"result":"unpaired"}'; end if;
  online := d.state='online' and d.seen>t-interval '30 seconds';
  relay := coalesce(d.relay_seen>t-interval '30 seconds',false);
  if op in ('sleep','shutdown') then
    update pulse_private.devices set state=op,seen=t,pending=null where id=ident;
    return '{"result":"ok"}';
  elsif op in ('online','relay') then
    if op='relay' then
      update pulse_private.devices set relay_seen=t where id=ident;
    end if;
    if d.deadline>t and ((op='relay')=(split_part(d.pending,':',1)='wake')) then
      cmd := d.pending;
      update pulse_private.devices set pending=null where id=ident;
    end if;
    return jsonb_build_object('result',coalesce(cmd,'none'),'target',d.target);
  elsif op='status' then
    return jsonb_build_object('result',case
      when online then 'online'
      when d.state in ('sleep','shutdown') and d.seen>t-interval '1 day'
        then d.state||':'||floor(extract(epoch from d.seen)*1000)::bigint
      else 'unknown' end,'target',d.target,'relay',relay);
  elsif op='send' then
    if payload !~ '^(sleep|shutdown|wake):[0-9]{10}:[0-9a-f]{16}:[A-Za-z0-9+/]{43}=$'
       or abs(extract(epoch from t)-split_part(payload,':',2)::bigint)>30
       or (d.pending is not null and d.deadline>t) or d.last_command=payload then
      return '{"result":"rejected"}';
    end if;
    if (case when split_part(payload,':',1)='wake' then relay else online end) then
      update pulse_private.devices set pending=payload,last_command=payload,deadline=t+interval '24 seconds' where id=ident;
      return '{"result":"queued"}';
    end if;
    return '{"result":"unavailable"}';
  end if;
  raise exception 'invalid operation';
end $$;
revoke execute on function public.pulse(text,text,text) from public, authenticated;
grant execute on function public.pulse(text,text,text) to anon;
