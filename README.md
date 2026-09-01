# Telephony Service

FreeSWITCH-based telephony platform that turns inbound calls into qualified
leads. Twilio delivers SIP traffic to FreeSWITCH; a Spring Boot event publisher
receives call events over the FreeSWITCH Event Socket and forwards them to a
lead service, which records every event and posts normalized leads to an
external registry.

This branch is a landing page. **All application code lives in the branches
below, and all deployment lives in a separate repository.**

---

## Repositories

| Repository | Contains |
|:---|:---|
| **Telephony-Service** (this repo) | Application source only — the Spring Boot services and the FreeSWITCH image with its call flow. |
| **[Telephony-Infrastructure](https://github.com/A5HW1NRA7AN/Telephony-Infrastructure)** | Everything needed to deploy: Terraform, Kubespray, Helm charts, the Docker Compose topology, and the Jenkins pipelines. |

Nothing in this repository knows about AWS accounts, clusters, registries or
credentials. To change how or where the system is deployed, change the
infrastructure repo.

---

## Branches

| Branch | Call flow | Description |
|:---|:---|:---|
| [`freeswitch`](../../tree/freeswitch) | Missed-call ingest | Caller hears a greeting; the call is logged and hung up, and the missed call becomes a lead. |
| [`freeswitch-ivr`](../../tree/freeswitch-ivr) | Multilingual IVR | Language menu (English / Amharic), then a credit-offer menu with accept / decline. The choice is carried through to the lead record. |

Both branches build the same three images and run on either deployment target
— standalone EC2 with Docker Compose, or Kubernetes with Helm. The target is
selected in the infrastructure repo, which is why there are no longer separate
`-kubernetes` branches.

The two branches differ in exactly two places:

- `freeswitch/conf/dialplan/public.xml` and the prompts in `freeswitch/audio/`
- the `ivrSelection` / `ivrLanguage` fields threaded through the Java services

```bash
git checkout freeswitch       # missed-call ingest
git checkout freeswitch-ivr   # multilingual IVR
```

---

## Architecture

```mermaid
flowchart LR
    T[Twilio SIP Trunk] -->|SIP / RTP| P[Proxy host<br/>iptables DNAT + Nginx]
    P --> FS[FreeSWITCH<br/>call flow + prompts]
    FS -->|outbound ESL :8084| EP[Event-Publisher<br/>Spring Boot]
    EP -->|POST /api/v1/call-events| LS[Lead-Service<br/>Spring Boot]
    LS --> DB[(PostgreSQL)]
    LS -->|normalized lead| R[Lead Registry API]
```

| Component | Role |
|:---|:---|
| **FreeSWITCH** | Terminates the Twilio trunk, runs the call flow, hands the channel to event-publisher over an outbound Event Socket. |
| **event-publisher** | Acts as the ESL server. Emits `CALL_START` / `CALL_ANSWER` / `CALL_HANGUP` to lead-service, with retry and on-disk spooling if lead-service is unreachable. |
| **lead-service** | Logs every event to `call_event_log`. On hangup, creates an idempotent row in `telephony_call_lead_ingest_log` and dispatches the lead to the registry with exponential backoff. |

---

## Where to look next

- Building and running locally, and the FreeSWITCH environment contract — the README on either code branch.
- The call-events API — `service/lead-service/README.md` on either code branch.
- Provisioning, pipelines and deployment — the infrastructure repo's `README.md` and `docs/setup_guide.md`.
