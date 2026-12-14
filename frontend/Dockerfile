# Frontend image (docker compose --profile app up --build): Nginx serves the built app and proxies
# /api to the backend, so the browser only talks to one origin. Build context: frontend/.

# Same major version as .nvmrc (checked by .github/scripts/frontend-docker.test.mjs).
ARG NODE_VERSION=26
FROM node:${NODE_VERSION}-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:1.30.9-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
