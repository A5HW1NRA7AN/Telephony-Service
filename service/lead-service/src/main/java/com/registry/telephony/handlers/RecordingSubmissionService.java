package com.registry.telephony.handlers;

import com.registry.telephony.api.CallEventRequest;
import com.registry.telephony.features.grievance.GrievancePayloadMapper;
import com.registry.telephony.features.grievance.GrievanceRegistryClient;
import com.registry.telephony.job.DispatchLeaseService;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Slf4j
public class RecordingSubmissionService {
  private final SubmissionClassifier classifier;
  private final CallAuditService audit;
  private final SubmissionIntakeService intake;
  private final SubmissionPayloadFactory payloads;
  private final SubmissionStore store;
  private final GrievanceRegistryClient grievances;
  private final WavRecordingValidator wav;
  private final DispatchLeaseService leases;

  public Map<String, String> submit(
      UUID recordingId, CallEventRequest metadata, MultipartFile audio) {
    log.info("Recording upload received recordingId={} bytes={}", recordingId, audio.getSize());
    classifier.normalize(metadata);
    if (!Integer.valueOf(2).equals(metadata.getSchemaVersion())
        || !GrievancePayloadMapper.SERVICE_ID.equals(metadata.getServiceId())
        || !recordingId.toString().equals(metadata.getRecordingId()))
      throw new IllegalArgumentException("Recording/call IDs and grievance metadata must match");
    if (metadata.getVoiceStatus() == null || metadata.getFinishReason() == null)
      throw new IllegalArgumentException("Recording voiceStatus and finishReason are required");
    grievances.validateSize(audio.getSize());
    String digest;
    try {
      digest = wav.validate(audio, metadata.getRecording());
    } catch (IOException ex) {
      throw new IllegalArgumentException("Unable to read recording");
    }
    log.info("Recording validated callId={} recordingId={} bytes={} voiceStatus={} finishReason={}",
        metadata.getUniqueId(), recordingId, audio.getSize(), metadata.getVoiceStatus(), metadata.getFinishReason());
    metadata.setEventType("RECORDING_READY");
    audit.save(metadata);
    var row = intake.receive(metadata, true);
    if (row == null)
      throw new ResponseStatusException(
          HttpStatus.UNPROCESSABLE_ENTITY,
          "Recording retained for review: caller, context or capture is not actionable");
    if (!grievances.configured()) {
      log.warn("Grievance dispatch unavailable callId={} recordingId={} reason=DESTINATION_NOT_CONFIGURED",
          metadata.getUniqueId(), recordingId);
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE, "Grievance endpoint is not configured");
    }
    var payload = payloads.create(metadata);
    var form = grievances.form(payload);
    var claim = store.claim(row.getId(), true, digest, payload);
    if (claim == null)
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Recording delivery is already in progress; retry later");
    if (claim.alreadySent()) {
      log.info("Grievance already delivered callId={} recordingId={} submissionId={}",
          claim.leadId(), recordingId, claim.id());
      return Map.of("status", "already_submitted", "recordingId", recordingId.toString());
    }
    try (var ignored = leases.maintain(claim)) {
      log.info("Sending grievance recording callId={} recordingId={} submissionId={} bytes={}",
          claim.leadId(), recordingId, claim.id(), audio.getSize());
      String response = grievances.post(form, audio, claim.leadId());
      // If this commit fails, the request must not acknowledge delivery. The source keeps its file.
      store.complete(claim, response);
      log.info("Grievance delivery committed callId={} recordingId={} submissionId={} status=SENT",
          claim.leadId(), recordingId, claim.id());
    } catch (Exception ex) {
      store.fail(claim, ex.getMessage(), true);
      Integer status = ex instanceof RestClientResponseException responseError
          ? responseError.getStatusCode().value() : null;
      log.warn("Grievance delivery failed callId={} recordingId={} submissionId={} httpStatus={} errorType={}",
          claim.leadId(), recordingId, claim.id(), status, ex.getClass().getSimpleName());
      throw new ResponseStatusException(
          HttpStatus.BAD_GATEWAY, "Central recording delivery was not durably acknowledged", ex);
    }
    return Map.of("status", "submitted", "recordingId", recordingId.toString());
  }
}
