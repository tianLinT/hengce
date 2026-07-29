package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 知兔持久资料批量补全任务状态。 */
@Data
public class ZhituBatchRefreshStatusVO {

    /** 知兔接口是否已启用并配置证书。 */
    private boolean configured;
    /** 后台任务是否正在运行。 */
    private boolean running;
    /** 每日请求上限。 */
    private int dailyLimit;
    /** 今日已记录的请求次数。 */
    private int usedToday;
    /** 今日剩余请求次数。 */
    private int remainingToday;
    /** 本次按剩余额度选中的待更新项数。 */
    private int total;
    /** 已处理项数。 */
    private int processed;
    /** 更新成功项数。 */
    private int success;
    /** 更新失败项数。 */
    private int failed;
    /** 当前仍缺失或过期的持久资料总数。 */
    private int staleTotal;
    /** 本轮识别为有效缓存并跳过的项数。 */
    private int skippedFresh;
    /** 当前证券名称和代码。 */
    private String currentSecurity;
    /** 当前更新的数据类型。 */
    private String currentDataType;
    /** 任务说明。 */
    private String message;
    /** 任务开始时间。 */
    private LocalDateTime startTime;
    /** 任务结束时间。 */
    private LocalDateTime finishTime;
}
