package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantMlModelVersionEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface QuantMlModelVersionDao extends BaseMapper<QuantMlModelVersionEntity> {

    @Select("SELECT * FROM t_quant_ml_model_version WHERE model_version = #{modelVersion} LIMIT 1")
    QuantMlModelVersionEntity selectByVersion(@Param("modelVersion") String modelVersion);

    @Select("SELECT * FROM t_quant_ml_model_version WHERE status = 'OBSERVING' ORDER BY create_time DESC, model_id DESC LIMIT 1")
    QuantMlModelVersionEntity selectLatestObserving();

    @Select("SELECT * FROM t_quant_ml_model_version ORDER BY create_time DESC, model_id DESC LIMIT 50")
    List<QuantMlModelVersionEntity> selectRecent();
}
