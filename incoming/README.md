# Gemini ZIP inbox

Upload this exact file into this folder using GitHub's **Add file → Upload files** interface:

`Sflip-feature-in-app-diagnostics-v2-fixed.zip`

Expected repository path:

`incoming/Sflip-feature-in-app-diagnostics-v2-fixed.zip`

Then open **Actions → Import Gemini Sflip ZIP → Run workflow** on branch `feature/in-app-diagnostics`.

The workflow validates archive paths and size, excludes GitHub workflows/secrets/import tooling, applies the source patch, runs `gradle verify`, removes the uploaded ZIP, and only then commits and pushes to `feature/in-app-diagnostics`. It never writes to `main`.

If verification fails, no source commit is pushed and the uploaded ZIP remains available for inspection/retry. Review the workflow logs before retrying.
