# Architecture Overview

- **Electron**: Main process manages the lifecycle and the Express server.
- **Server**: Express.js server providing API routes, WebSocket for real-time progress, and static file serving.
- **Frontend (Web)**: React application running both in Electron (desktop) and Chrome (mobile) for a consistent user experience.
- **Communication**: REST APIs for control and file transfer; WebSockets for progress updates and state sync.
