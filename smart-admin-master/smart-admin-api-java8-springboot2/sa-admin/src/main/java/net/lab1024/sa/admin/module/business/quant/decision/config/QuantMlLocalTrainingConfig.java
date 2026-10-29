package net.lab1024.sa.admin.module.business.quant.decision.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 本地挑战者模型训练开关；生产环境必须保持关闭。 */
@Data
@Component
@ConfigurationProperties(prefix = "quant.ml-local-training")
public class QuantMlLocalTrainingConfig {

    /** 仅本地开发环境启用，线上环境默认关闭。 */
    private boolean enabled;

    /** 可选项目根目录；留空时从JVM工作目录向上寻找训练脚本。 */
    private String projectRoot = "";

    /** Windows PowerShell命令或完整路径；留空时自动从Windows系统目录定位。 */
    private String powershellCommand = "";

    /** 可选Python命令；留空时优先使用tools/quant-ml/.venv。 */
    private String pythonCommand = "";

    /** 页面最多保留的最近日志行数。 */
    private int maxLogLines = 240;

    /** 单次训练允许的最长运行分钟数，包含Python依赖预检。 */
    private int maxRunMinutes = 120;

    /** 停止或超时后等待子进程正常退出的秒数，超过后强制结束。 */
    private int terminationGraceSeconds = 5;
}
