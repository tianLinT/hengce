package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialDisclosureEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;

@Mapper
public interface QuantFinancialDisclosureDao extends BaseMapper<QuantFinancialDisclosureEntity> {

    @Insert("INSERT INTO t_quant_financial_disclosure " +
            "(security_id, report_date, disclosure_date, provider, source, source_fetched_at, update_time) " +
            "VALUES (#{item.securityId}, #{item.reportDate}, #{item.disclosureDate}, #{item.provider}, " +
            "#{item.source}, #{item.sourceFetchedAt}, #{item.updateTime}) ON DUPLICATE KEY UPDATE " +
            "disclosure_date=VALUES(disclosure_date), source=VALUES(source), " +
            "source_fetched_at=VALUES(source_fetched_at), update_time=VALUES(update_time)")
    int upsert(@Param("item") QuantFinancialDisclosureEntity item);

    @Select("SELECT disclosure_date FROM t_quant_financial_disclosure WHERE security_id=#{securityId} " +
            "AND report_date=#{reportDate} ORDER BY CASE WHEN provider='CNINFO' THEN 0 ELSE 1 END LIMIT 1")
    LocalDate findActualDisclosureDate(@Param("securityId") Long securityId,
                                       @Param("reportDate") LocalDate reportDate);
}
