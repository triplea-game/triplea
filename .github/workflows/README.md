## Workflows

This folder contains "[github-action](https://github.com/features/actions)" configurations.

Generally for all changes we will run './verify' (all tests). On merge to main, we will
also deploy latest builds to the production servers with exception for servers that do not
support zero downtime deployments (they are not updated automatically).

The game installers are released once a day, if the game changed since the latest release. To
release right away, eg: an urgent fix or a revert, run
[Package and Upload Game Installers](https://github.com/triplea-game/triplea/actions/workflows/upload-game-installers.yml)
by hand with "Run workflow".

