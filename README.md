# Telephony Service

A FreeSWITCH application for English/Amharic farmer services. The application
collects credit requests, records grievances, and captures callback requests when
a caller leaves before choosing a service.

Development starts from application commit `68e32b9`, the source recorded for
`telephony-ec2` build #5. New implementation work lives on `dev`; `freeswitch`
retains that deployment baseline. Existing experimental changes remain stashed.

## Responsibilities

| Component | Responsibility |
|---|---|
| FreeSWITCH | Language/service menus, caller audio, keypad input, recording and a persistent upload spool |
| Event publisher | Inbound ESL observation, call metadata, HTTP retries and durable event spooling |
| Internal telephony lead-service | Audit, submission normalization, idempotency, JSON delivery and recording relay |
| Central lead API (separate repository) | Durable submission acceptance, private S3 storage, and routing to business applications |

The internal telephony lead-service is the Maven project in this repository. It
is distinct from the central API configured through `LEAD_REGISTRY_URL` and
`GRIEVANCE_REGISTRY_URL`.
Telephony does not need S3 credentials or its own S3 bucket.

Deployment topology, Terraform, Helm, Compose, credentials, and infrastructure
provisioning belong in
[Telephony-Infrastructure](https://github.com/A5HW1NRA7AN/Telephony-Infrastructure).
This repository contains the application images and their runtime interfaces.

## Service layout

```text
freeswitch/
  conf/                         FreeSWITCH configuration and thin XML entrypoint
  ivr/
    main.lua                    Shared call lifecycle
    registry.lua                Explicit ordered service registration
    shared/                     Menus, recording helpers and common audio
    services/
      access-to-credit/         Credit flow, README and audio/en + audio/am
      access-to-grievance/      Grievance flow, README and audio/en + audio/am
    templates/service/          Inactive copyable starter for another service
  tools/                        Persistent recording upload helper
  tests/                        Mocked call-flow and uploader checks
service/
  event-publisher/               Shared event transport
  lead-service/                  Shared intake/delivery and feature mappers
docs/                           Central API contract and operational requirements
```

Business services are modules in one application, not independently deployed
microservices. A new module supplies a stable ID, menu digit, localized prompts,
and a flow function. Shared code owns caller identity, retries and delivery.

## Caller behaviour

1. Select `1` for English or `2` for Amharic.
2. Select `1` for Access to Credit or `2` for Access to Grievance.
3. Each menu offers an initial prompt and two reminders, with ten seconds for
   input after each. Valid input during a prompt is accepted. Invalid input
   consumes the same attempt budget as no input.
4. Credit plays an acknowledgement and creates a `CREDIT_REQUEST`.
5. Grievance records caller-only audio after instructions and a beep. `#` or
   hangup ends recording. After speech has begun, five consecutive seconds of
   silence ends recording without a warning.
6. If no initial speech is detected for five seconds, play one localized warning
   and allow another five seconds after it finishes. Speech interrupts the
   warning and enters normal recording. Continued silence still creates a
   `RECORDED_GRIEVANCE` with captured audio and `voiceStatus=NO_SPEECH`.
7. Leaving before a service selection, or exhausting menu attempts, creates a
   general `CALLBACK_REQUEST` when a usable caller number is available.

There is no application-imposed recording duration limit. Silence detection uses
audio energy, not transcription or proof that meaningful speech was spoken.
Calibrate it using actual mobile calls and representative background noise.

## Audio and production readiness

Place verified mono, 8 kHz PCM WAV prompts in each service's `audio/en/` and
`audio/am/` directories. Shared prompts live under `ivr/shared/audio/`.
The bilingual language announcement has its own shared asset. Service READMEs
describe the required filenames and scripts.

New voice prompts are supplied and verified by the project team, including audio
generated through Google AI Studio. Test fixture audio is not production speech.
Enabled services must have all required prompts before the IVR accepts calls.

## Lead API contract

Credit uses JSON at `POST /leads/v1/initiate` (`LEAD_REGISTRY_URL`). Grievance
uses form fields and a binary WAV in `file` at `POST /grievance/v1/create`
(`GRIEVANCE_REGISTRY_URL`), as shown in the Leads API Postman collection.
FreeSWITCH still uploads `metadata` and `recording` to the internal lead-service.
See [the central API contract](docs/central-lead-api.md) for callback routing,
recording receipts, retries and the 10 MB audio limit.

## Build and verification

Use JDK 17 or newer and Maven:

```sh
mvn -f service/lead-service/pom.xml clean verify
mvn -f service/event-publisher/pom.xml clean verify

docker build -t telephony-lead-service ./service/lead-service
docker build -t telephony-event-publisher ./service/event-publisher
docker build -t telephony-freeswitch ./freeswitch
```

See each application's README and [runtime integration notes](docs/runtime-integration.md)
for configuration, recording recovery, database migrations and go-live checks.
No deployment is performed by building or testing this repository.
