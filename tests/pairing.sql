-- Run in a disposable database after cloud.sql, cloud_pairing.sql and cloud_pairing_confirmation.sql.
begin;
set local role anon;

do $$
declare
  mailbox text := repeat('A', 43) || '=';
  unregistered text := repeat('B', 43) || '=';
  first_ticket text := repeat('1', 64);
  second_ticket text := repeat('2', 64);
  box text := repeat('a', 128);
begin
  if has_table_privilege((select c.oid from pg_class c join pg_namespace n on n.oid = c.relnamespace
                         where n.nspname = 'pulse_private' and c.relname = 'pairing'), 'SELECT') then
    raise exception 'Invitation table is directly readable';
  end if;
  if public.pulse_pair_create(unregistered, first_ticket, box) ->> 'result' is distinct from 'unpaired' then
    raise exception 'Issued an invitation to an unregistered PC';
  end if;
  perform public.pulse(mailbox, 'online', '001122334455');
  perform public.pulse_pair_create(mailbox, first_ticket, box);
  perform public.pulse_pair_create(mailbox, second_ticket, box);
  if public.pulse_pair_status(mailbox) ->> 'confirmed' is distinct from 'false' then
    raise exception 'Issuing QR confirmed an unpaired PC';
  end if;
  if public.pulse_pair_claim(first_ticket) ->> 'sealed_key' is not null then
    raise exception 'A new QR did not invalidate the previous QR';
  end if;
  if public.pulse_pair_claim(second_ticket) ->> 'sealed_key' is distinct from box then
    raise exception 'The new invitation could not be redeemed';
  end if;
  if public.pulse_pair_status(mailbox) ->> 'confirmed' is distinct from 'true'
     or public.pulse_pair_status(unregistered) ->> 'confirmed' is distinct from 'false' then
    raise exception 'QR redemption status did not match the issuing PC';
  end if;
  if public.pulse_pair_claim(second_ticket) ->> 'sealed_key' is not null then
    raise exception 'An invitation was redeemed twice';
  end if;
  if public.pulse(mailbox, 'status') ->> 'result' is distinct from 'online' then
    raise exception 'Existing pairing status changed';
  end if;
  perform public.pulse_pair_create(mailbox, first_ticket, box);
end $$;

reset role;
update pulse_private.pairing set expires_at = clock_timestamp() - interval '1 second'
where ticket_id = decode(repeat('1', 64), 'hex');
set local role anon;

do $$
begin
  if public.pulse_pair_claim(repeat('1', 64)) ->> 'sealed_key' is not null then
    raise exception 'An expired invitation could still be redeemed';
  end if;
end $$;

rollback;
