# Telephony Service — Missed-Call Ingest

Application source for the FreeSWITCH telephony lead-generation platform,
**missed-call ingest call flow**.

This repository contains application code only. Everything needed to deploy it
— Terraform, Helm charts, Docker Compose topology, and the Jenkins pipelines —
lives in **[Telephony-Infrastructure](https://github.com/A5HW1NRA7AN/Telephony-Infrastructure)**.

---

## 1. Branches

| Branch | Call flow | Purpose |
|:---|:---|:---|
| `main` | — | Landing page and branch index. No code. |
| **`freeswitch`** | Missed-call ingest | Caller hears a greeting, the call is logged and hung up. **This branch.** |
| `freeswitch-ivr` | Multilingual IVR | Language menu (English / Amharic), then a credit-offer menu with accept / decline. |

Both code branches build the same three images and run on either deployment
target (EC2 Docker Compose or Kubernetes). The deployment target is chosen in
the infrastructure repo, not here — that is why there are no longer separate
`-kubernetes` branches.

---

## 2. Layout

```
.
├── freeswitch/                     # FreeSWITCH image: config, call flow, prompt
│   ├── Dockerfile
│   ├── conf/
│   │   ├── freeswitch.xml          # Modules, sofia SIP profile, ESL settings
│   │   └── dialplan/public.xml     # ← the missed-call flow
│   └── audio/greeting.wav
└── service/
    ├── event-publisher/            # Spring Boot ESL outbound listener
    └── lead-service/               # Spring Boot lead ingestion + call event log
```

---

## 3. Runtime flow

```mermaid
sequenceDiagram
    autonumber
    actor Twilio as Twilio SIP Trunk
    participant FS as FreeSWITCH
    participant EP as Event-Publisher<br/>(Spring Boot, ESL)
    participant LS as Lead-Service<br/>(Spring Boot)
    participant DB as PostgreSQL
    participant Registry as Lead Registry<br/>(external API)

    Twilio->>FS: Inbound SIP INVITE + RTP (via proxy DNAT)
    Note over FS: answer → play greeting → hand off
    FS->>EP: Outbound ESL socket (port 8084)
    EP->>FS: myevents; listen for CHANNEL_ANSWER / CHANNEL_HANGUP
    FS-->>EP: Call events
    EP->>LS: POST /api/v1/call-events
    LS->>DB: call_event_log (all events)
    LS->>DB: telephony_call_lead_ingest_log (HANGUP only, idempotent)
    LS->>Registry: POST normalized lead
    Registry-->>LS: 200 / error
    LS->>DB: processing status SENT / FAILED_RETRYABLE / FAILED_PERMANENT
```

Leads are created from `CHANNEL_HANGUP` only, keyed on `Linkedid` (falling back
to `Uniqueid`) so a redelivered event cannot produce a duplicate lead.
`LeadIngestStaleSweeper` re-drives rows stuck in `SENDING`.

---

## 4. Building locally

```bash
mvn -f service/lead-service/pom.xml clean package
mvn -f service/event-publisher/pom.xml clean package

docker build -t telephony-lead-service    ./service/lead-service
docker build -t telephony-event-publisher ./service/event-publisher
docker build -t telephony-freeswitch      ./freeswitch
```

The FreeSWITCH image reads three environment variables at start-up, via
`X-PRE-PROCESS env-set` in `freeswitch/conf/freeswitch.xml`:

| Variable | Meaning |
|:---|:---|
| `EXTERNAL_IP` | Public address advertised in SDP (`ext-sip-ip` / `ext-rtp-ip`) — the proxy Elastic IP |
| `FREESWITCH_ESL_PASSWORD` | Event Socket password |
| `EVENT_PUBLISHER_TARGET` | `host:port` of the event-publisher ESL listener (defaults to `127.0.0.1:8084`) |

That indirection is what lets the same image run under Docker Compose on EC2
and under Helm on Kubernetes without rebuilding.

### Application configuration

Both services are configured entirely through environment variables — see
`service/lead-service/src/main/resources/application.properties` and
`service/event-publisher/src/main/resources/application.yml`. Notable ones:
`DB_URL`, `DB_USER`, `DB_PASSWORD`, `LEAD_CONTEXT`, `LEAD_REGISTRY_URL`,
`LEAD_SERVICE_URL`.

---

## 5. Deploying

Deployment is driven from the infrastructure repo. Nothing in this repository
needs to change to deploy it.

| Target | Jenkins job | Pipeline |
|:---|:---|:---|
| Standalone EC2 | `telephony-ec2` | `jenkins/Jenkinsfile-ec2` with `APP_BRANCH=freeswitch` |
| Kubernetes | `telephony-missed-call` | `jenkins/Jenkinsfile-k8s` with `APP_BRANCH=freeswitch`, `VALUES_FILE=values-missedcall.yaml` |

See the infrastructure repo's `README.md` and `docs/setup_guide.md`.

---

## 6. API

`service/lead-service/README.md` documents `POST /api/v1/call-events`. Note
that the `ivrSelection` and `ivrLanguage` fields shown there are always empty
on this branch; they are populated only by `freeswitch-ivr`.
