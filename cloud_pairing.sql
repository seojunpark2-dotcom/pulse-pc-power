begin;

create table if not exists pulse_private.pairing (
  device_id bytea primary key references pulse_private.devices(id) on delete cascade,
  ticket_id bytea unique not null,
  sealed_key text not null,
  expires_at timestamptz not null
);
create index if not exists pulse_pairing_expiry on pulse_private.pairing (expires_at);
alter table pulse_private.pairing enable row level security;
revoke all on pulse_private.pairing from public, anon, authenticated;

create or replace function public.pulse_pair_create(mailbox text, ticket text, sealed_key text)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  device bytea := sha256(convert_to(mailbox, 'UTF8'));
begin
  if mailbox is null or mailbox !~ '^[A-Za-z0-9+/]{43}=$'
     or ticket is null or ticket !~ '^[a-f0-9]{64}$'
     or sealed_key is null or sealed_key !~ '^[a-f0-9]{128}$' then
    raise exception 'invalid invitation';
  end if;
  if not exists (select from pulse_private.devices where id = device) then
    return '{"result":"unpaired"}';
  end if;
  delete from pulse_private.pairing where expires_at <= clock_timestamp();
  insert into pulse_private.pairing values (
    device, decode(ticket, 'hex'), sealed_key, clock_timestamp() + interval '3 minutes'
  ) on conflict (device_id) do update set ticket_id = excluded.ticket_id,
    sealed_key = excluded.sealed_key, expires_at = excluded.expires_at;
  return '{"result":"created"}';
end $$;

create or replace function public.pulse_pair_claim(ticket text)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  secret_box text;
begin
  if ticket is null or ticket !~ '^[a-f0-9]{64}$' then
    raise exception 'invalid invitation';
  end if;
  delete from pulse_private.pairing p
    where p.ticket_id = decode(ticket, 'hex') and p.expires_at > clock_timestamp()
    returning p.sealed_key into secret_box;
  return jsonb_build_object('sealed_key', secret_box);
end $$;

revoke execute on function public.pulse_pair_create(text,text,text) from public, authenticated;
revoke execute on function public.pulse_pair_claim(text) from public, authenticated;
grant execute on function public.pulse_pair_create(text,text,text) to anon;
grant execute on function public.pulse_pair_claim(text) to anon;

commit;
