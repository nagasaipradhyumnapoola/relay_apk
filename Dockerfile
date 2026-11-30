FROM node:20-alpine

WORKDIR /app

# Install dependencies first for layer caching
COPY backend/package*.json ./
RUN npm install --omit=dev

# Copy web server and static frontend
COPY backend/ ./

ENV NODE_ENV=production
ENV PORT=3000

EXPOSE 3000

HEALTHCHECK --interval=30s --timeout=5s --start-period=5s --retries=3 \
  CMD wget -qO- http://localhost:3000/api/health || exit 1

CMD ["node", "server.js"]
