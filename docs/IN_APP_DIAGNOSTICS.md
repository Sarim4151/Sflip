# In-app diagnostics

Sflip writes a bounded JSON Lines diagnostic log to its app-private `files/diagnostics` directory.

## What is recorded

- App startup and uncaught exceptions.
- Local model file checks, model initialization and self-test.
- Inference start/completion/failure, cancellation, timeout and response-size limits.
- The bounded raw model response, followed by JSON extraction, parsing and plan-validation results.
- Native drawing compiler scene/frame progress and output counts.
- Native studio import start/completion/failure.

Script text is not logged directly, and credential-like fields are redacted. The generated model response is included because it is necessary to diagnose malformed or schema-invalid plans; the model may echo parts of the original script in that response. Review the export before sharing it.

## Exporting a report

Open **Create an animation → On-device script understanding → Export Diagnostic Log**. Choose a destination in Android's document picker. The report contains the current and previous log segments; each segment is bounded to approximately 2 MiB. Logs remain on the device unless the user exports them. Inspect the report for echoed script content before sharing it.

When reporting a failed animation attempt, export the log immediately after the failure and attach the resulting text file. Include the exact script and selected FPS/stage in the message if comfortable; the log records script length and settings but not the script itself.
