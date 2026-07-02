create or replace function public.delete_own_user(target_user uuid)
returns void
language plpgsql
security definer
set search_path = public, auth
as $$
begin
  delete from public.favorite_artists where user_id = target_user;
  delete from auth.users where id = target_user;
end;
$$;

revoke all on function public.delete_own_user(uuid) from public;
grant execute on function public.delete_own_user(uuid) to service_role;
