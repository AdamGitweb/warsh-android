# Warsh recitation app, Android wrapper

Builds the Android app for the Warsh recitation web app. The web app itself is downloaded at build time
from its Pages address and every file is checked against `sites/<name>.sha256`; a missing or changed file stops the build.

- Builds run by hand only (Actions > android-apk > Run workflow), from `main`, in the `release` environment, which needs the owner's approval.
- The signing key is never in this repository. It exists only as environment secrets and is deleted from the runner after the build.
- Pull requests and forks get no secrets and cannot start a signed build.
