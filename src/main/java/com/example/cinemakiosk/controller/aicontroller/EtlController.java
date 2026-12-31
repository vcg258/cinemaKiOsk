package com.example.cinemakiosk.controller.aicontroller;

import com.example.cinemakiosk.service.adminservice.AdminRoleService;
import com.example.cinemakiosk.service.ai.ETLService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/api/admin/etl")
@RequiredArgsConstructor
public class EtlController {
    private final ETLService etlService;
    private final AdminRoleService adminRoleService;

    @Operation(summary = "Upload Text File -> ETL PGVector ADD")
    @PostMapping(
            value = "/file",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<String> uploadFile(
            @RequestPart(value = "title", required = false) String title,
            @RequestPart("file") MultipartFile file
    ) throws IOException {
        String loginId = SecurityContextHolder.getContext().getAuthentication().getName();
        adminRoleService.validatePermission(loginId, "ROLE_ADMIN_MANAGEMENT"); // 프론트 매뉴얼 관리 화면과 같은 권한

        String result = etlService.etlFromFile(title, file);
        return ResponseEntity.ok(result);
    }
}
