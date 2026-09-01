package net.lab1024.sa.admin.module.business.quant.decision.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantMlModelVersionVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantMlTrainingStatusVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantMlModelArtifactService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantMlLocalTrainingService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.core.io.FileSystemResource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/** 机器学习挑战者模型只允许人工导入观察，不提供线上训练或自动启用接口。 */
@RestController
@RequestMapping("/quant/ml-model")
@Tag(name = "量化系统-挑战者模型")
public class QuantMlModelController {

    @Resource
    private QuantMlModelArtifactService artifactService;
    @Resource
    private QuantMlLocalTrainingService localTrainingService;

    @GetMapping("/training/status")
    @Operation(summary = "查询本地挑战者模型训练能力和任务状态")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantMlTrainingStatusVO> trainingStatus() {
        return ResponseDTO.ok(localTrainingService.status());
    }

    @PostMapping("/training/start")
    @Operation(summary = "启动本地挑战者模型训练", description = "只允许开发环境执行项目内固定脚本；线上环境始终关闭。")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<String> startTraining(
            @RequestParam String mode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        localTrainingService.start(mode, startDate, endDate);
        return ResponseDTO.okMsg("挑战者模型训练任务已在本地后台启动");
    }

    @PostMapping("/training/stop")
    @Operation(summary = "停止当前本地挑战者模型训练")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<String> stopTraining() {
        localTrainingService.stop();
        return ResponseDTO.okMsg("正在停止挑战者模型训练任务");
    }

    @GetMapping("/training/artifact/download")
    @Operation(summary = "下载最近一次本地训练制品")
    @SaCheckPermission("quant:factor:update")
    public ResponseEntity<FileSystemResource> downloadTrainingArtifact() {
        FileSystemResource resource = localTrainingService.artifactResource();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(resource.getFilename(), StandardCharsets.UTF_8).build().toString())
                .body(resource);
    }

    @PostMapping("/import")
    @Operation(summary = "导入挑战者模型制品", description = "校验通过后固定进入OBSERVING状态，不参与正式候选排序。")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<QuantMlModelVersionVO> importArtifact(@RequestParam MultipartFile file) {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return ResponseDTO.ok(artifactService.importArtifact(file, employeeId));
    }

    @GetMapping("/list")
    @Operation(summary = "查询挑战者模型版本")
    @SaCheckPermission("quant:factor:update")
    public ResponseDTO<List<QuantMlModelVersionVO>> list() {
        return ResponseDTO.ok(artifactService.list());
    }
}
