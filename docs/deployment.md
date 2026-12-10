# Deploying Novis (free tier)

| Part | Host | Notes |
|------|------|-------|
| Database | [Neon](https://neon.com) Postgres, free plan | Persistent, no credit card |
| Backend | [Render](https://render.com) web service, free plan | Sleeps after ~15 min idle; first request takes ~1 min to wake |
| Frontend | [Vercel](https://vercel.com), Hobby plan | |

## 1. Create the database (Neon)

1. Sign up at neon.com and create a project (any name, nearest region).
2. On the project dashboard, click **Connect**. You get a string like:

   ```
   postgresql://neondb_owner:AbC123xyz@ep-cool-name-123456.ap-southeast-1.aws.neon.tech/neondb?sslmode=require
   ```

3. Split it into three values for Spring Boot:

   | Render variable | Value from the example |
   |-----------------|------------------------|
   | `DATABASE_URL` | `jdbc:postgresql://ep-cool-name-123456.ap-southeast-1.aws.neon.tech/neondb?sslmode=require` |
   | `DATABASE_USERNAME` | `neondb_owner` |
   | `DATABASE_PASSWORD` | `AbC123xyz` |

   `DATABASE_URL` must start with `jdbc:postgresql://` and must **not** contain the username or password.
   Use the host **without** `-pooler` if Neon shows both.

## 2. Configure the backend (Render)

In the Render dashboard, open the `novis-banking` service, go to **Environment**, and set:

| Key | Value |
|-----|-------|
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `JWT_SECRET` | A **new** key: run `openssl rand -base64 32` on your Mac and paste the output |
| `DATABASE_URL` | From step 1 |
| `DATABASE_USERNAME` | From step 1 |
| `DATABASE_PASSWORD` | From step 1 |
| `CORS_ALLOWED_ORIGINS` | `https://novis-banking.vercel.app,https://novis-banking-*.vercel.app` (use your real Vercel domain) |
| `DEMO_ADMIN_PASSWORD` | A password you choose for `admin@novis.com`; keep it private |

Replace the old `JWT_SECRET`: the previous value was committed to the public repo, so anyone could forge login tokens with it.

Save, then **Manual Deploy → Deploy latest commit**. In the logs you should see:

```
PostgreSQL detected, using migrations from classpath:db/migration-postgresql
Successfully applied 4 migrations ...
Seeded ADMIN created: admin@novis.com
```

Check `https://novis-banking.onrender.com/actuator/health` returns `{"status":"UP"}`.

## 3. Frontend (Vercel)

`VITE_API_BASE_URL` must be `https://novis-banking.onrender.com/api`. Redeploy after any change to it.

## 4. Log in

| Who | How |
|-----|-----|
| Admin | `admin@novis.com` with your `DEMO_ADMIN_PASSWORD` |
| Customers | Register in the app; they get a 1,000 USD welcome deposit, and transfers unlock after an admin approves their KYC |

Accounts survive restarts and redeploys. The seeder never overwrites a password.

The frontend calls `/api` on Vercel, which `vercel.json` forwards to Render, so it works even without
`VITE_API_BASE_URL`. Setting `VITE_API_BASE_URL` makes the browser call Render directly instead, which
needs `CORS_ALLOWED_ORIGINS`, but copes better when Render is waking up.

## Troubleshooting

| Symptom | Cause / fix |
|---------|-------------|
| App won't start: `Could not resolve placeholder 'JWT_SECRET'` | `JWT_SECRET` not set on Render |
| `Network Error` / CORS error in the browser console | Vercel URL missing from `CORS_ALLOWED_ORIGINS` (no trailing slash needed) |
| `ADMIN admin@novis.com not created: no password configured` | Set `DEMO_ADMIN_PASSWORD` and redeploy |
| Data disappears after restart | `DATABASE_URL` not set, so the app fell back to in-memory H2 |
| First page load is slow | Render free tier was asleep; wait ~1 minute |

## Known limitation

Uploaded KYC documents are saved on Render's local disk, which is wiped on every redeploy and restart.
The database record survives, but the file does not. Moving uploads to object storage (e.g. Cloudflare R2 or S3)
would fix this.
