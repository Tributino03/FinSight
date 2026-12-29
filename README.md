# FinSight

[![CI](https://github.com/Tributino03/FinSight/actions/workflows/ci.yml/badge.svg)](https://github.com/Tributino03/FinSight/actions/workflows/ci.yml)

API de finanças pessoais em Spring Boot, com PostgreSQL, Redis e autenticação JWT.

## Pré-requisitos

- JDK 21
- Docker com Docker Compose

## Subindo do zero

1. Crie o `.env` e preencha as senhas e o `JWT_SECRET` (mínimo de 32 bytes, `openssl rand -hex 32`).
   `DB_USERNAME` e `DB_PASSWORD` precisam ser iguais a `POSTGRES_USER` e `POSTGRES_PASSWORD`.

   ```bash
   cp .env.example .env