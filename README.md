# Star Vanguard (Java + LLM Arcade)

A zero-dependency Java 17+ Swing/Java2D arcade space shooter featuring an asynchronous **LLM Alien Overlord & Wave Director**, packaged as a runnable JAR (`StarVanguardGame.jar`).

## Project Structure

```text
star-vanguard-java/
├── .vscode/                  # VS Code Java settings, launch config, and build task
├── resources/                # App icon, config.properties, and LLM prompt templates
├── src/com/starvanguard/     # Java source code (Main, GamePanel, LlmDirector, etc.)
├── .gitignore
├── README.md
├── build.ps1                 # Windows PowerShell build script -> StarVanguardGame.jar
└── build.sh                  # macOS/Linux build script -> StarVanguardGame.jar
```

## Features

- **Core Arcade Gameplay**:
  - Smooth 60 FPS Java2D canvas with starfield parallax, particles, screen shake, and pure-Java synthesized PCM sound effects.
  - 3 animated alien types (**Commander**, **Striker**, **Drone**), sinusoidal **Diving Raiders**, **Mystery UFOs**, 4 destructible **Energy Bunkers**, **Spread / Rapid / Shield** power-ups, combo multiplier (`x1`–`x5`), and persistent high score (`~/.star-vanguard-highscore.txt`).
- **Asynchronous LLM Integration (`LlmDirector.java`)**:
  - **Adaptive Wave Director**: Between waves, sends your telemetry (wave, score, accuracy, hits taken) to an LLM using `resources/prompts/wave_director.txt` to choose the next formation (`CLASSIC`, `V_WING`, `DIAMOND`, `FORTRESS`), speed, aggression, and an in-character alien transmission.
  - **Post-Game Tactical Debrief**: Generates a concise Game Over tactical critique using `resources/prompts/tactical_debrief.txt`.
  - **Zero-Freeze Offline Fallback**: Runs all LLM HTTP calls asynchronously via `java.net.http.HttpClient` and falls back seamlessly to `LOCAL-AI` heuristics if no API key is set or the network is unavailable.

## Controls

- **Move / Dodge**: `Arrow Keys` or `W A S D`
- **Shoot**: `Space`, `Z`, or `J` (toggle continuous Auto-Fire with `F`)
- **Pause / Resume**: `P`
- **Mute / Unmute SFX**: `M`

## Build & Run

Requires **JDK 17+** (zero external libraries or Maven/Gradle needed).

If Java is not installed on macOS yet:
```bash
brew install openjdk
```

### Build `StarVanguardGame.jar`

- **Windows (PowerShell)**:
  ```powershell
  .\build.ps1
  ```
- **macOS / Linux**:
  ```bash
  ./build.sh
  ```

### Run the JAR

```bash
java -jar StarVanguardGame.jar
```

## Optional LLM Configuration

Set **one** of the following environment variables before running:

- **Google Gemini** (default model: `gemini-2.5-flash`):
  ```bash
  export GEMINI_API_KEY="your-api-key"
  ```
- **OpenAI / OpenAI-compatible** (default model: `gpt-4o-mini`):
  ```bash
  export OPENAI_API_KEY="your-api-key"
  # Optional overrides:
  # export LLM_BASE_URL="https://api.openai.com/v1/chat/completions"
  # export LLM_MODEL="gpt-4o-mini"
  ```
- **Local Ollama**:
  ```bash
  export OLLAMA_MODEL="llama3.2"
  # Optional override:
  # export OLLAMA_HOST="http://localhost:11434"
  ```
