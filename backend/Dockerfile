# ── Stage 1: compilar ─────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jdk-alpine AS builder

WORKDIR /app
COPY ServidorRest.java .
RUN javac ServidorRest.java

# ── Stage 2: imagen mínima de ejecución ───────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine

WORKDIR /app
# Copiamos los .class generados en el stage anterior
COPY --from=builder /app/*.class .

EXPOSE 8080

CMD ["java", "ServidorRest"]
