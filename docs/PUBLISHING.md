# Releasing Unicraft

## Every release

1. Update `version` in `gradle.properties` and add a section to `CHANGELOG.md`.
2. On a Mac, run `./gradlew build` and `./tests/run-native.sh --live`, then test the JAR in Minecraft (see `docs/VERIFICATION.md`).
3. Create the GitHub release from tag `v<version>`, attach `build/libs/unicraft-<version>.jar` and paste the changelog section:

   ```
   gh release create v<version> build/libs/unicraft-<version>.jar --title "Unicraft <version>" --notes-file notes.md
   ```

4. The `release` workflow builds on macOS. If the release already has a JAR, it publishes that same JAR to Modrinth and CurseForge; otherwise it attaches its own build first.

## One-time store setup

Stores need an account and a manually created project; this cannot be automated.

1. Create the projects with the text and images in `docs/publishing/`:
   - **Modrinth:** project type Mod, as described in `LISTING.md`.
   - **CurseForge:** Minecraft → Mods.
2. In the GitHub repository settings (Secrets and variables → Actions), add:
   - **Variables:** `MODRINTH_ID` (the Modrinth project ID) and `CURSEFORGE_ID` (the numeric CurseForge project ID).
   - **Secrets:**
     - `MODRINTH_TOKEN`: a Modrinth personal access token with "Create versions".
     - `CURSEFORGE_TOKEN`: from CurseForge → API tokens.
3. To publish an existing release, re-run its `release` workflow (Actions → release → Re-run). Upload manually if you prefer.

Leaving a variable empty skips that store.
