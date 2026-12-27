set shell := ["bash", "-eu", "-o", "pipefail", "-c"]

# Show this help message
help:
    @just --list

# Install pre-commit hooks
setup:
    pre-commit install --hook-type pre-push

# Apply code formatting
format:
    ./gradlew spotlessApply

# Launch the headed TripleA game client (the main app)
run:
    ./gradlew :game-headed:run

# List the UI texts without a translation, eg: just translation-gaps de
translation-gaps language="":
    .build/translation-gaps {{ language }}
