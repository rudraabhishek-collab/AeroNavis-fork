# Mayura navigation instructions · #139

## Enable for the debug pilot

Configure the [AeroNavis proxy](../../../backend/sarvam_proxy/app.py) with its server-side Sarvam credential. Supply only its HTTPS origin to the debug build. Replace the example host with the host of the deployed proxy.

```sh
cd android
./gradlew :app:assembleDebug -PvoiceProxyOrigin=https://proxy.example
```

Select a supported non-English device language, install the synthetic pilot and preview a route. Check the translation option before Start. The choice resets for each trip. A blank origin, English, an unsupported locale or leaving the box unchecked keeps the app in English without translation requests. The device's Odia language code maps to the proxy's `od-IN`. This is the debug integration pending language settings in #141. Only the debug manifest adds Internet and connectivity permissions.

## Behavior

- Display the approved English instruction immediately. The coordinator requests translation on an I/O worker while local guidance continues. The driving screen consumes the translation only for an eligible maneuver.
- POST to `/api/v1/voice/translate` with `text`, `source_language_code` set to `en-IN`, and `target_language_code`. Instruction text can include place names. No separate coordinates, route geometry, trip IDs, audio or API credentials are included. The proxy selects `mayura:v1`.
- Require a matching `original_text` and a nonblank `translated_text`. Reject redirects. The request has a two-second deadline. A timeout, failed connection, missing connectivity, invalid response or proxy error leaves the English text available.
- Cache successful translations by exact instruction and target language in the trip's voice coordinator. Simultaneous matching calls share a lookup. Offline mode reuses an exact cache hit and returns the original instruction on a miss without contacting the proxy. Failures leave no cache entry. After two consecutive failures the default circuit breaker suppresses requests for 30 seconds.
- Cancel superseded work on route or step change, pause, arrival and Stop. Recheck the current request, maneuver, permission, fix age, pack and connectivity before applying a reply. Translation cannot authorize a cue, alter distance or reroute the vehicle.

## Checks

From `android/` with cached dependencies, run

```sh
./gradlew --offline --configure-on-demand :trip-coordinator-tests:test :feature:driving:test :feature:preview:test
./gradlew --offline --configure-on-demand :trip-coordinator-tests:offlineTest
```

The JVM harness compiles the voice sources alongside the coordinator. The second command uses macOS sandbox-exec to block egress. An OkHttp interceptor verifies the request and supplies synthetic responses. Tests exercise Hindi and Tamil, concurrent cache access, bad replies, timeout, offline fallback, reconnection, rerouting and late completion during pause. No real trip data or live Sarvam credential is required.

For device verification, simulate a pilot trip with a configured proxy. Verify the current instruction changes language while its distance stays unchanged. Disable connectivity and check that English returns on the next service check. Pause before a delayed reply and verify no guidance reappears. Real-device behavior and translation quality require separate verification.
