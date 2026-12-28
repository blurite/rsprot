# Publish RSProt to Maven Central

The [release workflow](.github/workflows/publish.yml) runs manually from the repository's default branch. It signs and uploads all published RSProt modules, including the protocol JAR with the bundled native libraries. Pull requests and ordinary pushes never trigger a release.

## One-time setup

In the repository that owns the release, open **Settings → Environments**, create `maven-central` and restrict deployments to the default branch. Add required reviewers if you want a separate approval before signing.

Create these [environment secrets](https://docs.github.com/en/actions/how-tos/write-workflows/choose-what-workflows-do/use-secrets). A fork's secrets do not transfer with a pull request.

| Secret | Value |
|---|---|
| `MAVEN_CENTRAL_USERNAME` | Username from a [Central Portal user token](https://central.sonatype.org/publish/generate-portal-token/) with access to the `net.rsprot` namespace |
| `MAVEN_CENTRAL_PASSWORD` | Password from the same token |
| `SIGNING_KEY` | Complete ASCII-armored private OpenPGP signing key, including its header and footer |
| `SIGNING_PASSWORD` | Passphrase for the private key, if protected |
| `SIGNING_KEY_ID` | Optional eight-character hexadecimal ID when selecting a signing subkey |

Make the corresponding [public key available to Maven Central](https://central.sonatype.org/publish/requirements/gpg/). To load an existing signing key without writing a private key file, run the following from a checkout of the publishing repository with GitHub CLI authenticated. Replace `KEY_FINGERPRINT` with the signing key's fingerprint.

```bash
gpg --armor --export-secret-keys KEY_FINGERPRINT | gh secret set SIGNING_KEY --env maven-central
gh secret set SIGNING_PASSWORD --env maven-central
```

The workflow supplies the secrets only to the release step. Gradle uses [in-memory signing](https://vanniktech.github.io/gradle-maven-publish-plugin/central/). Keep private keys and tokens out of source control, workflow inputs and artifacts.

## Release

1. Commit a new release version in [build.gradle.kts](build.gradle.kts) and update the dependency example in [README.md](README.md). Merge into the default branch.
2. Open **Actions → Publish to Maven Central → Run workflow**. Select the default branch and enter the exact committed version. Snapshot versions are excluded.
3. Choose **stage** (default) to review the signed deployment in [Central Portal](https://central.sonatype.com/publishing/deployments) and click **Publish** there. Choose **publish** for automatic publication after Central validation. Use one mode per release.
4. Approve the environment deployment if prompted. Check the deployment status in Central Portal before retrying a failed upload.

The workflow [builds and tests the bundle](.github/workflows/update-parity.yml) on Linux, Windows and macOS before the signing job starts. Each supported resident revision must pass the [full replay against its own Kotlin encoder](BENCHMARKS.md#packaged-jar-parity). The release runner checks the protocol JAR's SHA-256, restores it to Gradle's output directory and skips the two tasks that would rebuild it. Gradle builds the remaining modules and signs the publications from the same commit.
