package com.projectestimation.backend.document.upload;

import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.projectestimation.backend.common.response.ApiResponse;
import com.projectestimation.backend.document.upload.OpportunityDocumentUploadService.DownloadableDocument;

@RestController
@RequestMapping("/api/v1/opportunities/{opportunityId}/documents")
public class OpportunityDocumentUploadController {

    private final OpportunityDocumentUploadService uploadService;

    public OpportunityDocumentUploadController(OpportunityDocumentUploadService uploadService) {
        this.uploadService = uploadService;
    }

    @GetMapping("/modules")
    public ResponseEntity<ApiResponse<List<DocumentModuleOptionDto>>> getSupportedModules(
            @PathVariable Long opportunityId) {
        List<DocumentModuleOptionDto> modules = uploadService.getSupportedModules();
        return ResponseEntity.ok(ApiResponse.success("Supported document modules retrieved successfully", modules));
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<DocumentUploadResponse>> uploadDocument(
            @PathVariable Long opportunityId,
            @RequestParam("module") String module,
            @RequestPart("file") MultipartFile file) {
        DocumentUploadResponse response = uploadService.uploadDocument(opportunityId, module, file);
        HttpStatus status = ("UPDATED_EXISTING".equals(response.operation())
                || "REPLACED_WITH_NEW_VERSION".equals(response.operation())) ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .body(ApiResponse.success(response.message(), response));
    }

    @GetMapping("/current")
    public ResponseEntity<ApiResponse<CurrentDocumentInfoDto>> getCurrentDocument(
            @PathVariable Long opportunityId,
            @RequestParam("module") String module) {
        CurrentDocumentInfoDto info = uploadService.getCurrentDocumentInfo(opportunityId, module);
        return ResponseEntity.ok(ApiResponse.success("Current document metadata retrieved successfully", info));
    }

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<List<DocumentVersionHistoryDto>>> getDocumentHistory(
            @PathVariable Long opportunityId,
            @RequestParam("module") String module) {
        List<DocumentVersionHistoryDto> history = uploadService.getDocumentHistory(opportunityId, module);
        return ResponseEntity.ok(ApiResponse.success("Document version history retrieved successfully", history));
    }

    @GetMapping("/current/file")
    public ResponseEntity<byte[]> getCurrentDocumentFile(
            @PathVariable Long opportunityId,
            @RequestParam("module") String module,
            @RequestParam(value = "recordId", required = false) Long recordId,
            @RequestParam(value = "download", defaultValue = "false") boolean download) {
        DownloadableDocument doc = uploadService.loadCurrentDocumentFile(opportunityId, module, recordId);
        String disposition = download ? "attachment" : "inline";
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition + "; filename=\"" + doc.fileName() + "\"")
                .contentType(doc.mediaType())
                .body(doc.bytes());
    }
}
