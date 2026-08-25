package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantKlineDrawingDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineDrawingEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantKlineDrawingQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantKlineDrawingSaveForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantKlineDrawingVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;

/** 用户K线画线服务。 */
@Service
public class QuantKlineDrawingService {

    private static final int MAX_PAYLOAD_LENGTH = 200_000;

    @Resource
    private QuantKlineDrawingDao drawingDao;

    public ResponseDTO<QuantKlineDrawingVO> get(QuantKlineDrawingQueryForm form) {
        QuantKlineDrawingEntity entity = selectOwned(form);
        return ResponseDTO.ok(entity == null ? null : SmartBeanUtil.copy(entity, QuantKlineDrawingVO.class));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<QuantKlineDrawingVO> save(QuantKlineDrawingSaveForm form) {
        if (StringUtils.length(form.getPayloadJson()) > MAX_PAYLOAD_LENGTH) {
            return ResponseDTO.userErrorParam("画线内容过大，请先清理部分旧标注后再保存");
        }
        Long employeeId = currentEmployeeId();
        String adjustType = normalizeAdjustType(form.getChartMode(), form.getAdjustType());
        QuantKlineDrawingEntity entity = selectOwned(form);
        LocalDateTime now = LocalDateTime.now();
        if (entity == null) {
            entity = new QuantKlineDrawingEntity();
            entity.setEmployeeId(employeeId);
            entity.setSecurityId(form.getSecurityId());
            entity.setChartMode(form.getChartMode());
            entity.setPeriod(form.getPeriod());
            entity.setAdjustType(adjustType);
            entity.setCreateTime(now);
        }
        entity.setDrawingCount(form.getDrawingCount());
        entity.setLockedFlag(Boolean.TRUE.equals(form.getLockedFlag()));
        entity.setHiddenFlag(Boolean.TRUE.equals(form.getHiddenFlag()));
        entity.setPayloadJson(form.getPayloadJson());
        entity.setUpdateTime(now);
        if (entity.getDrawingId() == null) drawingDao.insert(entity);
        else drawingDao.updateById(entity);
        return ResponseDTO.ok(SmartBeanUtil.copy(entity, QuantKlineDrawingVO.class));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> delete(QuantKlineDrawingQueryForm form) {
        QuantKlineDrawingEntity entity = selectOwned(form);
        if (entity != null) drawingDao.deleteById(entity.getDrawingId());
        return ResponseDTO.ok();
    }

    private QuantKlineDrawingEntity selectOwned(QuantKlineDrawingQueryForm form) {
        return drawingDao.selectOne(new LambdaQueryWrapper<QuantKlineDrawingEntity>()
                .eq(QuantKlineDrawingEntity::getEmployeeId, currentEmployeeId())
                .eq(QuantKlineDrawingEntity::getSecurityId, form.getSecurityId())
                .eq(QuantKlineDrawingEntity::getChartMode, form.getChartMode())
                .eq(QuantKlineDrawingEntity::getPeriod, form.getPeriod())
                .eq(QuantKlineDrawingEntity::getAdjustType, normalizeAdjustType(form.getChartMode(), form.getAdjustType()))
                .last("LIMIT 1"));
    }

    private String normalizeAdjustType(String chartMode, String adjustType) {
        if ("minute".equals(chartMode)) return "realtime";
        return StringUtils.defaultIfBlank(adjustType, "forward");
    }

    private Long currentEmployeeId() {
        Long id = AdminRequestUtil.getRequestUserId();
        if (id == null) throw new BusinessException("无法获取当前登录用户");
        return id;
    }
}