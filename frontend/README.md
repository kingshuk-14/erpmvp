# AlphaVyne ERP — front end (React 18 + Vite)

Talks to the Spring Boot service through `/api/finance` (proxied to `localhost:8080` in dev).

```bash
npm install
npm run dev     # http://localhost:5173  (start the backend first, see ../README.md)
npm test        # 10 client tests (money, fiscal calendar, pre-flight draft check, API error handling)
npm run build
```
All accounting rules and reports live in the backend; this app only displays results and pre-checks the
entry form so the Post button can be disabled with helpful hints. The server stays the authority.
`src/modules/finance/frameworks.js` holds line labels used by the account form; the server validates
every mapping, so a stale label can only affect what the dropdown offers, never what is accepted.
