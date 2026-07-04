# delete-account Edge Function

Deletes the caller's account and all associated data from Supabase.

## Deployment

```bash
# Deploy the function
supabase functions deploy delete-account

# Set the required secret (run once)
supabase secrets set SUPABASE_SERVICE_ROLE_KEY=<the-key>
```

The `SUPABASE_SERVICE_ROLE_KEY` must be set in the supabase project's secret store for the function to authenticate with the admin client. The function reads it at runtime via `Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")`.

## How it works

1. Reads the caller's JWT from the `Authorization` header.
2. Extracts the user id from the JWT payload (`sub` claim).
3. Creates a Supabase admin client with the `service_role` key.
4. Calls the `delete_own_user(uuid)` Postgres function (SECURITY DEFINER) which atomically deletes the user's `favorite_artists` rows and the user from `auth.users` in a single transaction.

The function ignores any request body — the caller is identified solely by the JWT.
