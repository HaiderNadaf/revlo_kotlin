-- ============================================================================
-- Revlo — lock the database down to "each user sees only their own row"
-- ============================================================================
-- Run once in: Supabase dashboard → SQL Editor → New query → paste → Run.
-- Safe to re-run.
--
-- BEFORE: the policies allowed ANYONE holding the public app key to read and
-- write EVERY user's row. That key ships inside the app, so anyone could pull
-- it out of the APK and read all users' data.
--
-- AFTER: only a signed-in user can touch a row, and only the row whose
-- clerk_id equals their own Supabase user id (auth.uid()). The Android app
-- already signs in with Supabase Auth and writes clerk_id = that user id, so
-- nothing in the app needs to change. The delete-account Edge Function uses
-- the service-role key, which bypasses these rules by design.
-- ============================================================================

-- 1) Remove the old "everyone can do everything" policies.
drop policy if exists "anon access users"     on public.users;
drop policy if exists "anon access user_data" on public.user_data;

-- 2) Signed-out visitors (the anon role) get no access at all.
revoke all on public.users     from anon;
revoke all on public.user_data from anon;

-- 3) Signed-in users keep table access; the policies below limit it to their row.
grant select, insert, update, delete on public.users     to authenticated;
grant select, insert, update, delete on public.user_data to authenticated;

alter table public.users     enable row level security;
alter table public.user_data enable row level security;

-- 4) Own-row-only policies.
drop policy if exists "own row: user_data" on public.user_data;
create policy "own row: user_data" on public.user_data
  for all to authenticated
  using      (clerk_id = auth.uid()::text)
  with check (clerk_id = auth.uid()::text);

drop policy if exists "own row: users" on public.users;
create policy "own row: users" on public.users
  for all to authenticated
  using      (clerk_id = auth.uid()::text)
  with check (clerk_id = auth.uid()::text);

-- 5) Check: this should list ONLY the two "own row" policies.
select tablename, policyname, roles, cmd
from pg_policies
where schemaname = 'public' and tablename in ('users', 'user_data');
