package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternStrategyVersionEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface QuantPatternStrategyVersionDao extends BaseMapper<QuantPatternStrategyVersionEntity> {

    /** 发布事务内锁定当前生效版本，串行化版本切换。 */
    @Select("SELECT * FROM t_quant_pattern_strategy_version WHERE active_flag = 1 FOR UPDATE")
    List<QuantPatternStrategyVersionEntity> lockActive();

    /** 锁定单个草稿，防止保存、验证和发布并发覆盖。 */
    @Select("SELECT * FROM t_quant_pattern_strategy_version WHERE version_id = #{versionId} FOR UPDATE")
    QuantPatternStrategyVersionEntity lockById(Long versionId);
}