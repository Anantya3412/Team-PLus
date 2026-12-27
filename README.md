# Teams+ 1.0.0

A Paper plugin for Minecraft 1.21.11. Requires Java 21.

## Build

Run `gradle build` with Gradle 8.14+ and Java 21. The plugin JAR is created in `build/libs/`.

Alternatively, upload this source folder to a GitHub repository. The included GitHub Actions workflow builds the JAR and publishes it as a workflow artifact.

## Install

Put `TeamsPlus-1.0.0.jar` in the server's `plugins` folder and restart the Paper server.

## Main commands

- `/team create <name>`, `/team invite <player>`, `/team accept <team>`
- `/team leave`, `/team kick <player>`, `/team disband`
- `/team info`, `/team members`, `/team list`
- `/team promote <player>`, `/team demote <player>`, `/team transfer <player>`
- `/team sethome`, `/team home`
- `/team setwarp <name>`, `/team warps`, `/team warp <name>`
- `/team echest`, `/team chat`, `/team pvp`
- `/team color <colour>`, `/team settings`
- `/team rename <name>`, `/team ally <team>`, `/team unally <team>`

Owner and co-owner can invite players and set the shared home and warps. Only the owner can disband, transfer ownership, promote/demote, change team colour, or change friendly fire. Team echest is shared by all members and stores 27 slots.

Team data and echests are saved in the plugin folder. There is no combat timer or combat command restriction feature.

## Notes

- `teams.max-members` and `teams.max-warps` are configurable in `config.yml`.
- Team colours use Bukkit scoreboard teams for TAB/nametag formatting. Other plugins that also manage scoreboard teams may conflict.
- This source package has not been compiled in this environment; use the included GitHub Actions workflow to build and verify the JAR.
