begin;

create table if not exists pulse_private.pairing_confirmations (
  device_id bytea primary key references pulse_private.devices(id) on delete cascade
);
alter table pulse_private.pairing_confirmations enable row level security;
revoke all on pulse_private.pairing_confirmations from public, anon, authenticated;

create or replace function public.pulse_pair_claim(ticket text)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  secret_box text;
  claimed_device bytea;
begin
  if ticket is null or ticket !~ '^[a-f0-9]{64}$' then
    raise exception 'invalid invitation';
  end if;
  delete from pulse_private.pairing p
    where p.ticket_id = decode(ticket, 'hex') and p.expires_at > clock_timestamp()
    returning p.sealed_key, p.device_id into secret_box, claimed_device;
  if found then
    insert into pulse_private.pairing_confirmations(device_id) values (claimed_device)
      on conflict (device_id) do nothing;
  end if;
  return jsonb_build_object('sealed_key', secret_box);
end $$;

create or replace function public.pulse_pair_status(mailbox text)
returns jsonb language plpgsql security definer set search_path = '' as $$
begin
  if mailbox is null or mailbox !~ '^[A-Za-z0-9+/]{43}=$' then
    raise exception 'invalid mailbox';
  end if;
  return jsonb_build_object('confirmed', exists (
    select from pulse_private.pairing_confirmations
    where device_id = sha256(convert_to(mailbox, 'UTF8'))
  ));
end $$;

revoke execute on function public.pulse_pair_claim(text) from public, authenticated;
revoke execute on function public.pulse_pair_status(text) from public, authenticated;
grant execute on function public.pulse_pair_claim(text) to anon;
grant execute on function public.pulse_pair_status(text) to anon;

commit;
