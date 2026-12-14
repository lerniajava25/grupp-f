# Frontend development

Call the API with a relative path, for example `fetch('/api/health')`. Never write a host or port:
the browser only talks to one origin, so there is no CORS to set up, and the same code works in both
setups below.

## Run locally

You need Docker and Node (version in `frontend/.nvmrc`). Create `.env` once with
`./scripts/init-env.sh`.

| | For writing code | Everything in Docker |
|---|---|---|
| Start | `docker compose --profile app up -d --build backend`, then in `frontend/`: `npm ci` and `npm run dev` | `docker compose --profile app up -d --build` |
| Open | <http://localhost:5173> (updates when you save) | <http://localhost:8081> (run the command again to see changes) |
| `/api` goes through | Vite's proxy, `frontend/vite.config.ts` | Nginx, `frontend/nginx.conf` |

The backend can also run in IntelliJ, see the README, "Testa själv". The Vite proxy expects it on
port 8080, so keep `BACKEND_PORT=8080` in `.env`. To change the port 8081, set `FRONTEND_PORT`.

## API docs

- **Swagger UI:** <http://localhost:8080/swagger-ui.html>, where you can try every endpoint. It is on
  the backend's port, not the frontend's.
- **Images:** [api-images.md](api-images.md) (upload, AI suggestion, show a stored image)
- **Cases:** [api-cases.md](api-cases.md)
- **Municipalities:** [api-municipalities.md](api-municipalities.md)

## Good to know

- Errors from the backend are JSON (`title`, `detail`, `status`). Nginx itself can answer with HTML:
  `413` for a request over 11 MB and `502` while the backend is down. Check `response.ok` before you
  read the body as JSON.
- An image analysis can take over a minute when the AI is overloaded, so show that it is working.
- In Docker, paths that are not files return `index.html`, so client-side routes survive a reload.

## Before you push

In `frontend/`: `npm run lint`, `npm test` and `npm run build`. CI also builds the Docker image and
checks that it serves the app and reaches `/api/health`.
