# Project Memory

AI-powered conversation continuity platform that imports conversations from ChatGPT, Claude, Gemini, and other AI tools and preserves structured project memory in SQLite via a modular Node.js + Express backend powered by OpenRouter.

> **Security Notice (Prototype Auth Mode)**: This version runs as a **private single-user prototype** with an auth-ready owner middleware (`attachOwnerContext` and `owner_id` scoping on all SQLite queries). **Do not deploy it publicly** until authentication is enabled.

---

## Project Structure

```text
.
├── backend/
│   ├── src/
│   │   ├── config/env.js
│   │   ├── routes/apiRoutes.js
│   │   ├── controllers/
│   │   │   ├── systemController.js
│   │   │   ├── conversationController.js
│   │   │   └── projectController.js
│   │   ├── services/
│   │   │   ├── openRouterService.js
│   │   │   ├── analysisService.js
│   │   │   └── continuationPromptService.js
│   │   ├── parsers/index.js
│   │   ├── middleware/
│   │   │   ├── security.js
│   │   │   └── upload.js
│   │   ├── database/
│   │   │   ├── db.js
│   │   │   └── projectRepository.js
│   │   ├── validators/schemas.js
│   │   ├── utils/
│   │   │   ├── errors.js
│   │   │   └── extractors.js
│   │   ├── app.js
│   │   └── server.js
│   ├── data/uploads/
│   ├── .env.example
│   └── package.json
├── frontend/
│   └── AILIMIT.html            # Standalone integrated HTML frontend
├── src/                        # Vite + React frontend mirroring AILIMIT.html
├── server.ts                   # Full-stack Express + Vite server (port 3000)
├── data/uploads/               # Temporary upload directory (auto-cleaned)
└── .env.example
```

---

## Prerequisites

- **Node.js 22+** (uses the built-in `node:sqlite` `DatabaseSync` engine — no C++ compiler needed)
- An **OpenRouter API key** (optional for local parsing/CRUD; required for AI extraction via `openrouter/free` or another OpenRouter model)

---

## Installation & Environment Configuration

```bash
# Install dependencies (from workspace root)
npm install

# Copy environment template
cp .env.example .env
```

Edit `.env`:

```env
OPENROUTER_API_KEY=your_openrouter_api_key_here
OPENROUTER_MODEL=openrouter/free
OPENROUTER_BASE_URL=https://openrouter.ai/api/v1
PORT=3000
DATABASE_PATH=./data/project-memory.db
UPLOAD_DIR=./data/uploads
MAX_UPLOAD_MB=20
CORS_ORIGIN=
```

Never expose `OPENROUTER_API_KEY` to the frontend, commit it to git, or store it in `localStorage`.

---

## Database Initialization

SQLite initializes automatically on server startup via `backend/src/database/db.js`:
- Enables `PRAGMA foreign_keys = ON;` and `PRAGMA journal_mode = WAL;`
- Creates tables: `projects`, `conversations`, `messages`, `project_goals`, `decisions`, `tasks`, `code_references`, `links`, `analysis_runs`
- Adds indexes for project/conversation/task lookups

---

## Starting the Server

```bash
# Integrated full-stack server (Express API + React frontend on port 3000)
npm run dev

# Or standalone backend serving frontend/AILIMIT.html directly
cd backend && npm install && npm start
```

---

## API Endpoints

| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/api/health` | Backend, SQLite stats, and AI configuration status (no secrets) |
| `POST` | `/api/ai/test` | Sends a minimal test prompt to OpenRouter and returns real connectivity status |
| `GET` | `/api/ai/models` | Lists available/configured OpenRouter models |
| `POST` | `/api/conversations/import` | Multipart upload (`files`, max 20 MB each: `.pdf`, `.json`, `.txt`, `.md`, `.markdown`, `.html`, `.htm`). Cleans temp files after parsing. |
| `POST` | `/api/conversations/analyze` | Runs multi-stage OpenRouter analysis with Zod validation (or explicit `mode: "parse-only"` for local message/code/link storage without AI). |
| `GET` | `/api/projects` | Lists projects owned by the active user scope |
| `POST` | `/api/projects` | Creates a new project |
| `GET` | `/api/projects/:id` | Returns complete structured project memory |
| `PUT` | `/api/projects/:id` | Updates project metadata |
| `DELETE` | `/api/projects/:id` | Deletes a project and cascades related records |
| `PATCH` | `/api/projects/:id/tasks/:taskId` | Toggles task status (`completed` / `pending`) and updates progress |
| `POST` | `/api/projects/:id/continuation-prompt` | Generates a structured continuation prompt for `ChatGPT`, `Claude`, `Gemini`, or `Custom AI` |
| `GET` | `/api/projects/:id/conversations` | Returns imported conversation history and messages |
| `GET` | `/api/projects/:id/links` | Returns extracted safe `http(s)` links |

### Example Requests

```bash
# Health check
curl http://localhost:3000/api/health

# Create a project
curl -X POST http://localhost:3000/api/projects \
  -H "Content-Type: application/json" \
  -d '{"name":"Shop App","description":"Mobile checkout prototype"}'

# Import a conversation file
curl -X POST http://localhost:3000/api/conversations/import \
  -F "files=@./chat-export.json"

# Generate a continuation prompt
curl -X POST http://localhost:3000/api/projects/1/continuation-prompt \
  -H "Content-Type: application/json" \
  -d '{"targetAi":"Claude"}'
```

---

## Testing

```bash
# Run deterministic unit tests (extractors, parsers, continuation prompt builder)
npm test

# Type check & production build
npm run lint
npm run build
```

---

## Known Limitations

- **Single-user prototype**: No login screen yet. Add session/JWT authentication inside `attachOwnerContext` before public deployment.
- **Scanned/image-only PDFs**: Text extraction requires selectable text in PDFs; OCR is not included.
- **Free model availability**: `openrouter/free` routes to available free providers which may occasionally rate-limit or return non-JSON text; Zod validation rejects invalid AI responses honestly instead of inventing data.
