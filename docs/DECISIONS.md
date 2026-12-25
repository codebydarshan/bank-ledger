# Decisions

## 1. Database passwords live in an uncommitted `.env` file

**Date:** 25 December 2026

**Chosen:** a `.env` file that Git ignores, plus a committed `.env.example` with fake values.

**Why:** it keeps important private keys confidential. At the same time, it shows other
users which keys the `.env` file needs, so they can set their own on their computer.

**Rejected:**

- Password written in `compose.yaml`: it would be public and stay in the Git history.
- Docker secrets files: more setup than a local database needs.
