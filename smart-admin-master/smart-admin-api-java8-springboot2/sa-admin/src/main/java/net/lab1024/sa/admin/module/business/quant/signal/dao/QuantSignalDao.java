package net.lab1024.sa.admin.module.business.quant.signal.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.signal.domain.entity.QuantSignalEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;

/** 策略研究信号持久化接口。 */
@Mapper
public interface QuantSignalDao extends BaseMapper<QuantSignalEntity> {

    /** 依赖现有唯一键原子写入，允许收盘任务重试或多实例重复触发。 */
    @Insert("INSERT INTO t_quant_signal (strategy_id, security_id, trade_date, signal_stage, signal_type, " +
            "trigger_price, ma26, ma60, signal_message, source_timestamp, create_time) VALUES (" +
            "#{strategyId}, #{securityId}, #{tradeDate}, #{signalStage}, #{signalType}, #{triggerPrice}, " +
            "#{ma26}, #{ma60}, #{signalMessage}, #{sourceTimestamp}, NOW()) " +
            "ON DUPLICATE KEY UPDATE trigger_price = VALUES(trigger_price), ma26 = VALUES(ma26), " +
            "ma60 = VALUES(ma60), signal_message = VALUES(signal_message), " +
            "source_timestamp = VALUES(source_timestamp)")
    int upsertCloseSignal(QuantSignalEntity signal);
}
