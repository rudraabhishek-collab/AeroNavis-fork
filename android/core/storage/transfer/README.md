# Regional pack staging (#24)

This Java 17 library runs on a background executor. It uses a private staging
root such as `File(context.noBackupFilesDir, "region-transfers").toPath()`.
Keep the installed catalog and active files outside this root. Supply a
trusted verifier that selects an allowed publisher key by ID and checks the
detached signature against the original manifest bytes. The synthetic HMAC
verifier exists only in JVM tests. Production key provisioning is external.

## Caller contract

Provide a `RegionTransfer.Request` containing region, version, exact ZIP
length, maximum expanded asset bytes and the trusted highest accepted
release sequence (zero for a confirmed first install). Refuse unknown
release history upstream. The worker requires a strictly newer release.
The app version check tracks Android versionName 0.1.0.

Pass either `ArchiveSource.https(url)` or a fresh local stream supplier to
`stage`. For example, a caller with a document picker grant can use

```kotlin
val source = ArchiveSource.local {
    context.contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException()
}
val result = worker.stage(request, source, { stopped.get() }) { progress ->
    report(progress.received(), progress.expected())
}
```

The worker reports synced byte counts, including the initial offset.
A full count still requires verification. Only a returned `Staged` result
is eligible for #31. That consumer must recheck the trusted release floor,
move the verified directory into its catalog and preserve trip pins.
A second attempt returns BUSY while the slot is locked or a verified
directory awaits pickup. No active pointer changes here.

## Transport, space and cleanup

- ZIP the files from [the builder](../../../../tools/pack-builder/README.md)
  relative to the output root without directory entries. Include the exact
  canonical manifest and detached signature. Only the nine #23 asset paths
  and those two metadata files are accepted. Entries become regular files
  under a new private directory. Sizes are checked before and during copying.
- Available space already excludes the retained active version. Require
  remaining ZIP bytes plus the expansion budget plus 1 MiB for metadata and
  filesystem overhead. SPACE can be retried after freeing space. STORAGE
  reports filesystem errors. Checkpoints are safe to retry after write errors.
- HTTPS uses identity encoding without redirects. Persist only total length,
  synced offset and a digest of resource identity plus strong ETag.
  A changed URL, including refreshed signed query parameters, can cause a
  full restart. Local streams and missing or weak ETags restart at zero.
  INTERRUPTED retains the partial download. Retry with fresh credentials.
  Every MiB and on normal interruption, sync the prefix before atomically
  replacing its checkpoint. Resume at the smaller of saved and actual length.
- CANCELLED deletes the partial and checkpoint when cancellation is observed.
  Cancellation is cooperative between reads, with a 30-second HTTPS read
  timeout. Invalid responses, archives, signatures, compatibility, release
  order, sizes and digests also discard the partial. An incomplete expansion
  is removed on exit or on retry after a crash. Successful staging removes
  transport files and retains the signed manifest, signature and attribution.

## Synthetic review evidence

From the repository root with Gradle 9.1.0 and Java 17+ run

```sh
python3 -m unittest discover -s tools/pack-builder
(cd android && ./gradlew --configure-on-demand :core:storage:transfer:test)
```

The test ZIP uses the synthetic inputs and test signer from
`tools/pack-builder/test_pack_builder.py`. The HTTPS tests use a simulated
connection. Observed results on JDK 25 with Java 17 compilation follow.

| Scenario | Expected and observed |
| --- | --- |
| Interrupt at 731 bytes and create a new worker | Requested bytes from 731 and verified the pack |
| Truncate to 450 bytes or append unsynced bytes | Resumed at 450 or 731 respectively |
| Changed or weak validator | Restarted at zero |
| Bad range, corrupt digest, oversized entry, traversal or invalid signature | No verified output |
| Insufficient space, cancellation or incompatible release | Explicit failure with prior region readable |
| Valid local import | Staged release 1 including ODbL attribution |

Device storage behavior, real HTTPS distribution (#26), app scheduling,
Android network permission and activation (#31) are outside this JVM check.
