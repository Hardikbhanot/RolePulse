# RolePulse

Multi-user, portal-isolated job discovery, natural resume tailoring, Gmail 24h alert ingestion, and Chrome extension autofill workspace built with **React + Java Spring Boot + PostgreSQL + Ollama/Gemini + Playwright**.

## Core Features

1. **Multi-User Auth & Isolated Workspaces:** Register or sign in (`/api/auth/register`, `/api/auth/login`). Every user has isolated resumes, preferences, discovered jobs, Gmail OAuth tokens, and application tracking.
2. **Resume Upload & Raw Experience Builder:** Upload `.pdf`/`.txt`/`.md` CVs or brain-dump raw work notes into a human-voiced resume with automated AI-cliché auditing.
3. **24-Hour Freshness & Strictly Separated Portals:** Live public India ATS boards (Greenhouse, Lever, Ashby) + public APIs/RSS (Remotive, Jobicy, Himalayas, WeWorkRemotely, HN India), plus isolated lanes for `LinkedIn`, `Naukri`, `Foundit`, and `Indeed`.
4. **Gmail 24h Alert Sync & Server-Side Drafts:** Connect Gmail via official Google OAuth2 to ingest daily LinkedIn/Naukri/Indeed alerts and save Gmail drafts with your PDF resume attached (only shown when a recruiter email is present).
5. **Dual AI Mode:** Local **Ollama** (`SPRING_PROFILES_ACTIVE=local`) or deployed **Gemini** (`SPRING_PROFILES_ACTIVE=deployed`), with an offline grounded engine fallback.
6. **Chrome / Brave Extension (`chrome-extension/`):** Passively detects LinkedIn hiring posts with recruiter emails, drafts natural outreach, and smart-fills arbitrary job application forms.

## Quick Start

### 1. Configure Environment
Copy `.env.example` to `backend/.env.local` (gitignored) and fill in your PostgreSQL / AI / optional Google OAuth values:
```bash
cp .env.example backend/.env.local
```

### 2. Start Spring Boot Backend (`:8080`)
```bash
cd backend
set -a && source .env.local && set +a
mvn spring-boot:run
```

### 3. Start React Frontend (`:5173`)
```bash
cd frontend
npm install
npm run dev
```

### 4. Load Chrome / Brave Extension
1. Open `chrome://extensions` or `brave://extensions` and enable **Developer mode**.
2. Click **Load unpacked** and select `chrome-extension/`.
3. Open the extension → **Settings** → sign in with your RolePulse email & password.
