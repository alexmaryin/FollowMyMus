import { createClient } from "npm:@supabase/supabase-js@2";

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response(null, {
      status: 204,
      headers: {
        "Access-Control-Allow-Origin": "*",
        "Access-Control-Allow-Methods": "POST, OPTIONS",
        "Access-Control-Allow-Headers": "authorization, content-type",
      },
    });
  }

  const authHeader = req.headers.get("Authorization");
  if (!authHeader?.startsWith("Bearer ")) {
    return new Response("Unauthorized", { status: 401 });
  }

  let userId: string;
  try {
    const jwt = authHeader.slice(7);
    const payload = JSON.parse(atob(jwt.split(".")[1]));
    if (!payload.sub) {
      return new Response("Unauthorized", { status: 401 });
    }
    userId = payload.sub;
  } catch {
    return new Response("Unauthorized", { status: 401 });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!supabaseUrl || !serviceRoleKey) {
    console.error("Missing SUPABASE_URL or SUPABASE_SERVICE_ROLE_KEY");
    return new Response("Internal Server Error", { status: 500 });
  }

  const adminClient = createClient(supabaseUrl, serviceRoleKey, {
    auth: { persistSession: false },
  });

  try {
    const { error } = await adminClient.rpc("delete_own_user", {
      target_user: userId,
    });
    if (error) {
      console.error("delete_own_user rpc failed:", error.message);
      return new Response("Internal Server Error", { status: 500 });
    }
  } catch (err) {
    console.error("delete_own_user rpc threw:", (err as Error).message);
    return new Response("Internal Server Error", { status: 500 });
  }

  return new Response(null, { status: 200 });
});
