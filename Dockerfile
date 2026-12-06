FROM node:22-alpine

WORKDIR /app

COPY cloudflare-worker/worker.js ./cloudflare-worker/worker.js
COPY server/node-server.mjs ./server/node-server.mjs
COPY releases ./releases

RUN mkdir -p /data && chown -R node:node /app /data

USER node

ENV PORT=8787 \
    HOST=0.0.0.0 \
    DB_PATH=/data/tqd-parental.db \
    APK_DIR=/app/releases \
    SERVE_LOCAL_APKS=true

EXPOSE 8787

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
  CMD node -e "fetch('http://127.0.0.1:8787/api/app/latest').then(r=>process.exit(r.ok?0:1)).catch(()=>process.exit(1))"

CMD ["node", "server/node-server.mjs"]
