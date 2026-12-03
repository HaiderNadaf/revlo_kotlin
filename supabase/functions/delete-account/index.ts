/**
 * Supabase Edge Function: delete-account
 *
 * Permanently deletes the CALLING user's account and cloud data:
 *   1. their `user_data` row (the cloud backup of alarms, history, stats),
 *   2. their Supabase Auth user (email, password, profile).
 *
 * The app calls it with the signed-in user's access token. The function looks
 * the user up from that token, so a user can only ever delete THEIR OWN account.
 * It uses the project's service-role key, which Supabase injects into every
 * Edge Function automatically and which never leaves the server.
 *
 * No third-party imports — plain fetch against Supabase's own APIs — so the
 * function can't fail to boot.
 *
 * Deploy (dashboard): Edge Functions → Deploy a new function → name it
 * "delete-account" → paste this file → Deploy. Keep "Verify JWT" ON.
 */

// @ts-nocheck — runs on Deno (Supabase Edge runtime), not in the app.

const SUPABASE_URL = Deno.env.get('SUPABASE_URL') ?? '';
const SERVICE_KEY = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY') ?? '';

const CORS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'authorization, apikey, content-type',
  'Access-Control-Allow-Methods': 'POST, OPTIONS',
};

function json(body: unknown, status: number): Response {
  return new Response(JSON.stringify(body), { status, headers: { ...CORS, 'Content-Type': 'application/json' } });
}

const admin = (path: string, init: RequestInit = {}) =>
  fetch(`${SUPABASE_URL}${path}`, {
    ...init,
    headers: {
      apikey: SERVICE_KEY,
      Authorization: `Bearer ${SERVICE_KEY}`,
      'Content-Type': 'application/json',
      ...(init.headers ?? {}),
    },
  });

Deno.serve(async (req: Request) => {
  if (req.method === 'OPTIONS') return new Response('ok', { headers: CORS });
  if (req.method !== 'POST') return json({ error: 'Method not allowed' }, 405);
  if (!SUPABASE_URL || !SERVICE_KEY) return json({ error: 'Server is not configured' }, 500);

  // 1) Who is calling? Resolve the user from THEIR access token.
  const token = (req.headers.get('Authorization') ?? '').replace(/^Bearer\s+/i, '');
  if (!token) return json({ error: 'Not signed in' }, 401);

  const who = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
    headers: { apikey: SERVICE_KEY, Authorization: `Bearer ${token}` },
  });
  if (!who.ok) return json({ error: 'Session expired. Sign in again, then delete.' }, 401);
  const user = await who.json();
  const id: string | undefined = user?.id;
  if (!id) return json({ error: 'Not signed in' }, 401);

  // 2) Delete their cloud backup row.
  const data = await admin(`/rest/v1/user_data?clerk_id=eq.${encodeURIComponent(id)}`, { method: 'DELETE' });
  if (!data.ok && data.status !== 404) {
    const detail = await data.text().catch(() => '');
    console.error(`user_data delete failed for ${id}: ${data.status} ${detail}`);
    return json({ error: 'Could not delete your data. Try again.' }, 500);
  }

  // 2b) Delete their profile row in `users`, if the table has one (older app versions wrote it).
  const profile = await admin(`/rest/v1/users?clerk_id=eq.${encodeURIComponent(id)}`, { method: 'DELETE' });
  if (!profile.ok && profile.status !== 404) {
    console.warn(`users row delete for ${id}: ${profile.status} ${await profile.text().catch(() => '')}`);
  }

  // 3) Delete the login account itself.
  const del = await admin(`/auth/v1/admin/users/${encodeURIComponent(id)}`, { method: 'DELETE' });
  if (!del.ok) {
    const detail = await del.text().catch(() => '');
    console.error(`auth user delete failed for ${id}: ${del.status} ${detail}`);
    return json({ error: 'Could not delete your account. Try again.' }, 500);
  }

  console.log(`deleted account ${id}`);
  return json({ deleted: true }, 200);
});
