FROM node:22-alpine
WORKDIR /app
COPY server.cjs ./
RUN mkdir -p /data && chown node:node /data
USER node
ENV HOST=0.0.0.0 PORT=8080 VAULT_DIR=/data BEHIND_TLS_PROXY=1
EXPOSE 8080
CMD ["node","server.cjs"]
