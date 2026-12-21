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
@RequestMapping("/api/v1/opportunities/{opportunityId}/reviews")
public class ReviewDocumentUploadController {

    private final ReviewDocumentUploadService reviewUploadService;

    public ReviewDocumentUploadController(ReviewDocumentUploadService reviewUploadService) {
        this.reviewUploadService = reviewUploadService;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ReviewVersionHistoryDto>> uploadReview(
            @PathVariable Long opportunityId,
            @RequestParam("module") String module,
            @RequestParam(value = "reviewType", required = false) String reviewType,
            @RequestPart("file") MultipartFile file) {
        ReviewVersionHistoryDto result = reviewUploadService.uploadReview(opportunityId, module, reviewType, file);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Review document uploaded as ACTIVE version " + result.versionNumber(), result));
    }

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<List<ReviewVersionHistoryDto>>> getReviewHistory(
            @PathVariable Long opportunityId,
            @RequestParam("module") String module,
            @RequestParam(value = "reviewType", required = false) String reviewType) {
        List<ReviewVersionHistoryDto> history = reviewUploadService.getReviewHistory(opportunityId, module, reviewType);
        return ResponseEntity.ok(ApiResponse.success("Review version history retrieved successfully", history));
    }

    @GetMapping("/current/file")
    public ResponseEntity<byte[]> downloadReviewFile(
            @PathVariable Long opportunityId,
            @RequestParam("module") String module,
            @RequestParam(value = "reviewType", required = false) String reviewType,
            @RequestParam(value = "recordId", required = false) Long recordId,
            @RequestParam(value = "download", defaultValue = "true") boolean download) {
        DownloadableDocument doc = reviewUploadService.loadReviewFile(opportunityId, module, reviewType, recordId);
        String disposition = download ? "attachment" : "inline";
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition + "; filename=\"" + doc.fileName() + "\"")
                .contentType(doc.mediaType())
                .body(doc.bytes());
    }
}
