# Telephony Service

Application components for a FreeSWITCH telephony platform. The service handles
calls, publishes call events, and forwards submissions to configured APIs.

[Telephony-Infrastructure](https://github.com/A5HW1NRA7AN/Telephony-Infrastructure)
manages deployment configuration and automation.

## Branches

| Branch | Purpose |
|---|---|
| `main` | Sync with the organization repository |
| `develop` | Application development |
| `staging` | Integration and validation before release |
| `freeswitch` | Deployed application baseline |

## Repository layout

| Directory | Component |
|---|---|
| [`freeswitch/`](freeswitch/) | SIP configuration, call handling, and audio assets |
| [`service/event-publisher/`](service/event-publisher/) | Call-event publisher |
| [`service/lead-service/`](service/lead-service/) | Event intake, persistence, and API delivery |

## Build and test

The Java services require JDK 17 and Maven.

```sh
mvn -f service/event-publisher/pom.xml verify
mvn -f service/lead-service/pom.xml verify
```

Build the application images with Docker.

```sh
docker build -t telephony-freeswitch ./freeswitch
docker build -t telephony-event-publisher ./service/event-publisher
docker build -t telephony-lead-service ./service/lead-service
```

Runtime settings are defined in the FreeSWITCH configuration and each Java
service's application configuration. Supply environment values through the
deployment configuration.
