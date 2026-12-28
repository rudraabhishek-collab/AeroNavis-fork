# Device retest record · #57

**Status — unverified for every Android row.** Use an isolated test profile with synthetic trips only. Do not attach raw device, network, crash, backup or transfer artifacts to the repository. Use a reviewer-approved private location, restrict access and delete captures after review. Keep only redacted results here.

Record one row per control, build variant and configuration. Copy the following header into a private worksheet.

```csv
build,variant,deviceClass,api,orientation,insets,font,talkback,screen,control,consent,expected,observed,status,severity,owner,retest,reviewer
```

## Screen pass

1. Test each API band in the [matrix](README.md). Include a compact phone, a cutout device, gesture navigation and three-button navigation. Test both orientations, default font, 160% and the device maximum. Record unsupported combinations as unverified. Repeat after rotation and foreground notification re-entry.
2. Operate every listed control using touch and then TalkBack. Confirm a unique accessible name, state, role, logical focus order, visible focus, a working action and an unclipped target at least 48 × 48 dp. Open the keyboard during search. Reach all notices, the final diagnostic reading and every summary value. Repeat under daylight while parked. Sample actual foreground/background colors, including changing map backgrounds. Apply 4.5:1 for normal text and 3:1 for large text and essential controls.
3. Replay the synthetic journey including repeated fixes, ambiguity, recovery and Stop. Require no precise arrow or countdown while paused. Check audible announcements once per meaningful change. Revoke precise access during guidance and while GPS is absent. Confirm listener and service teardown, no subsequent recording, no stale cue and a fresh permission check on restart.

## Privacy pass

1. Use a disposable installation and a fresh random synthetic trip marker for each run. Keep the marker private. Identify the intended storage destination and validate every detector against a separate local positive-control fixture. Never send a marker to a production service. If the installed variant cannot inject a marker or inspect a surface, mark that check unverified.
2. Repeat with untouched defaults, explicit denial, history only, voice only and both enabled where supported. Check withdrawal mid-trip, during save, after completion and across restart. Test a controlled write failure and low storage in the disposable profile. The trip must stop, show a generic failure and avoid silent retries. Confirm no saved row without valid consent. With consent, allow only the declared aggregate record. Check deletion, retention, database sidecars and temporary files.
3. Inspect authorized test-network traffic from startup through backgrounding, stop and restart. Use the team's instrumented build and an isolated test proxy to inspect pre-encryption payloads. Account for background processes and queued retries. Compare allowed fields with the consent shown. A blocked connection or opaque TLS capture alone cannot establish payload absence. Require zero trace markers in outbound data. Inspect local logs, notifications, crash metadata, minidumps, screenshot attachments, pending reports and post-restart uploads using an approved synthetic crash fixture.
4. Inspect packaged permissions and extraction rules for both build variants. Exercise legacy backup where supported, current backup and restore to a clean profile, and a separate supported device-to-device migration. Confirm the test transport actually ran using a non-sensitive control. Check for the marker and aggregate records in the restored app, databases and preferences. A skipped transport is unverified.
5. For each sink record whether observation was possible, consent state, count, pass/fail, owner and next retest. Stop field testing on exposure or unresolved critical accessibility controls. Route sensitive evidence privately to the maintainers. Require reviewer approval before clearing #58 or #62.
