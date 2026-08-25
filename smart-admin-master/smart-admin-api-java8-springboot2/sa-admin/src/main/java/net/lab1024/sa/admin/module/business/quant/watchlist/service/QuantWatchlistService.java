package net.lab1024.sa.admin.module.business.quant.watchlist.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.module.business.quant.watchlist.dao.QuantWatchlistGroupDao;
import net.lab1024.sa.admin.module.business.quant.watchlist.dao.QuantWatchlistItemDao;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistGroupEntity;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistItemEntity;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.form.WatchlistGroupSaveForm;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.form.WatchlistItemAddForm;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo.WatchlistGroupVO;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo.WatchlistQuoteVO;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo.WatchlistSecurityVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 用户自选业务实现。
 *
 * <p>负责自选分组和条目的归属校验、增删改查，以及分组行情的批量获取。</p>
 */
@Slf4j
@Service
public class QuantWatchlistService {

    @Resource
    private QuantWatchlistGroupDao groupDao;
    @Resource
    private QuantWatchlistItemDao itemDao;
    @Resource
    private QuantMarketService marketService;
    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<List<WatchlistGroupVO>> listGroups() {
        Long employeeId = currentEmployeeId();
        List<QuantWatchlistGroupEntity> groups = groupDao.selectList(new LambdaQueryWrapper<QuantWatchlistGroupEntity>()
                .eq(QuantWatchlistGroupEntity::getEmployeeId, employeeId)
                .eq(QuantWatchlistGroupEntity::getDeletedFlag, false)
                .orderByAsc(QuantWatchlistGroupEntity::getSort)
                .orderByAsc(QuantWatchlistGroupEntity::getGroupId));
        if (groups.isEmpty()) {
            QuantWatchlistGroupEntity defaultGroup = new QuantWatchlistGroupEntity();
            defaultGroup.setEmployeeId(employeeId);
            defaultGroup.setGroupName("默认自选");
            defaultGroup.setSort(0);
            defaultGroup.setDefaultFlag(true);
            defaultGroup.setDeletedFlag(false);
            groupDao.insert(defaultGroup);
            groups = Collections.singletonList(defaultGroup);
        }
        List<Long> groupIds = groups.stream().map(QuantWatchlistGroupEntity::getGroupId).collect(Collectors.toList());
        Map<Long, Long> countMap = itemDao.selectList(new LambdaQueryWrapper<QuantWatchlistItemEntity>()
                        .in(QuantWatchlistItemEntity::getGroupId, groupIds))
                .stream().collect(Collectors.groupingBy(QuantWatchlistItemEntity::getGroupId, Collectors.counting()));
        List<WatchlistGroupVO> result = SmartBeanUtil.copyList(groups, WatchlistGroupVO.class);
        result.forEach(group -> group.setItemCount(countMap.getOrDefault(group.getGroupId(), 0L)));
        return ResponseDTO.ok(result);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> saveGroup(WatchlistGroupSaveForm form) {
        Long employeeId = currentEmployeeId();
        Long duplicateCount = groupDao.selectCount(new LambdaQueryWrapper<QuantWatchlistGroupEntity>()
                .eq(QuantWatchlistGroupEntity::getEmployeeId, employeeId)
                .eq(QuantWatchlistGroupEntity::getGroupName, form.getGroupName())
                .eq(QuantWatchlistGroupEntity::getDeletedFlag, false)
                .ne(form.getGroupId() != null, QuantWatchlistGroupEntity::getGroupId, form.getGroupId()));
        if (duplicateCount > 0) {
            return ResponseDTO.userErrorParam("自选分组名称已存在");
        }
        QuantWatchlistGroupEntity entity;
        if (form.getGroupId() == null) {
            entity = new QuantWatchlistGroupEntity();
            entity.setEmployeeId(employeeId);
            entity.setDefaultFlag(false);
            entity.setDeletedFlag(false);
        } else {
            entity = getOwnedGroup(form.getGroupId());
        }
        entity.setGroupName(form.getGroupName());
        entity.setSort(form.getSort());
        entity.setRemark(form.getRemark());
        if (entity.getGroupId() == null) {
            groupDao.insert(entity);
        } else {
            groupDao.updateById(entity);
        }
        return ResponseDTO.ok();
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> deleteGroup(Long groupId) {
        QuantWatchlistGroupEntity group = getOwnedGroup(groupId);
        if (Boolean.TRUE.equals(group.getDefaultFlag())) {
            return ResponseDTO.userErrorParam("默认自选分组不能删除");
        }
        itemDao.delete(new LambdaQueryWrapper<QuantWatchlistItemEntity>().eq(QuantWatchlistItemEntity::getGroupId, groupId));
        group.setDeletedFlag(true);
        groupDao.updateById(group);
        return ResponseDTO.ok();
    }

    public ResponseDTO<String> addItem(WatchlistItemAddForm form) {
        getOwnedGroup(form.getGroupId());
        marketService.getSecurity(form.getSecurityId());
        Long count = itemDao.selectCount(new LambdaQueryWrapper<QuantWatchlistItemEntity>()
                .eq(QuantWatchlistItemEntity::getGroupId, form.getGroupId())
                .eq(QuantWatchlistItemEntity::getSecurityId, form.getSecurityId()));
        if (count > 0) {
            return ResponseDTO.userErrorParam("该标的已在当前自选分组中");
        }
        QuantWatchlistItemEntity entity = SmartBeanUtil.copy(form, QuantWatchlistItemEntity.class);
        itemDao.insert(entity);
        return ResponseDTO.ok();
    }

    public ResponseDTO<String> deleteItem(Long itemId) {
        QuantWatchlistItemEntity item = itemDao.selectById(itemId);
        if (item == null) {
            return ResponseDTO.userErrorParam("自选标的不存在");
        }
        getOwnedGroup(item.getGroupId());
        itemDao.deleteById(itemId);
        return ResponseDTO.ok();
    }

    public ResponseDTO<List<WatchlistQuoteVO>> getQuotes(Long groupId, boolean forceRefresh) {
        getOwnedGroup(groupId);
        List<QuantWatchlistItemEntity> items = itemDao.selectList(new LambdaQueryWrapper<QuantWatchlistItemEntity>()
                .eq(QuantWatchlistItemEntity::getGroupId, groupId)
                .orderByAsc(QuantWatchlistItemEntity::getSort)
                .orderByAsc(QuantWatchlistItemEntity::getItemId));
        if (items.isEmpty()) {
            return ResponseDTO.ok(Collections.emptyList());
        }
        List<Long> securityIds = items.stream().map(QuantWatchlistItemEntity::getSecurityId).collect(Collectors.toList());
        List<QuantSecurityEntity> securities = marketService.getSecurities(securityIds);
        Map<Long, QuantSecurityEntity> securityMap = securities.stream()
                .collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, Function.identity()));
        Map<Long, RealtimeQuoteVO> quoteMap = new HashMap<>();
        try {
            List<RealtimeQuoteVO> realtimeQuotes = marketService.getRealtimeQuotes(securities, forceRefresh);
            if (realtimeQuotes != null) {
                quoteMap = realtimeQuotes.stream()
                        .collect(Collectors.toMap(RealtimeQuoteVO::getSecurityId, Function.identity(), (a, b) -> a));
            }
        } catch (Exception e) {
            log.warn("自选分组实时行情刷新失败，降级为本地自选与最近日K参考 groupId={}, forceRefresh={}, error={}",
                    groupId, forceRefresh, e.getMessage());
        }
        List<WatchlistQuoteVO> result = new ArrayList<>();
        for (QuantWatchlistItemEntity item : items) {
            RealtimeQuoteVO quote = quoteMap.get(item.getSecurityId());
            WatchlistQuoteVO vo = quote == null ? new WatchlistQuoteVO() : SmartBeanUtil.copy(quote, WatchlistQuoteVO.class);
            QuantSecurityEntity security = securityMap.get(item.getSecurityId());
            vo.setItemId(item.getItemId());
            vo.setGroupId(groupId);
            vo.setSort(item.getSort());
            vo.setRemark(item.getRemark());
            vo.setSecurityId(item.getSecurityId());
            if (security != null) {
                vo.setSymbol(security.getSymbol());
                vo.setSecurityName(security.getSecurityName());
                vo.setSecurityType(security.getSecurityType());
            }
            if (quote == null) {
                fillDailyFallbackQuote(vo, security);
            }
            result.add(vo);
        }
        return ResponseDTO.ok(result);
    }


    /**
     * TickFlow 等实时数据源不可用时，仍然返回本地自选标的，并用最近一根日K做只读参考。
     *
     * <p>注意：这里会统一标记 delayedFlag=true，调用方不能把它当作盘中实时价格做交易信号。</p>
     */
    private void fillDailyFallbackQuote(WatchlistQuoteVO vo, QuantSecurityEntity security) {
        vo.setDelayedFlag(true);
        vo.setSession("DAILY_FALLBACK");
        if (security == null || security.getSecurityId() == null) {
            vo.setTrendStatus("行情暂不可用");
            return;
        }
        List<QuantDailyQuoteEntity> history = dailyQuoteDao.selectRecentKlines(security.getSecurityId(), "forward", 60);
        if (history == null || history.isEmpty()) {
            vo.setTrendStatus("行情暂不可用");
            return;
        }
        QuantDailyQuoteEntity latest = history.get(0);
        vo.setLastPrice(latest.getClosePrice());
        vo.setPrevClose(latest.getPrevClose());
        vo.setOpenPrice(latest.getOpenPrice());
        vo.setHighPrice(latest.getHighPrice());
        vo.setLowPrice(latest.getLowPrice());
        vo.setVolume(latest.getVolume());
        vo.setAmount(latest.getAmount());
        if (latest.getTradeDate() != null) {
            vo.setQuoteTime(LocalDateTime.of(latest.getTradeDate(), LocalTime.of(15, 0)));
        }
        fillChange(vo, latest);
        vo.setMa26(calculateMa(history, 26));
        vo.setMa60(calculateMa(history, 60));
        vo.setTrendStatus(resolveFallbackTrendStatus(vo.getLastPrice(), vo.getMa26(), vo.getMa60()));
    }

    private void fillChange(WatchlistQuoteVO vo, QuantDailyQuoteEntity latest) {
        if (latest.getClosePrice() == null || latest.getPrevClose() == null
                || latest.getPrevClose().compareTo(BigDecimal.ZERO) == 0) {
            return;
        }
        BigDecimal changeAmount = latest.getClosePrice().subtract(latest.getPrevClose());
        vo.setChangeAmount(changeAmount);
        vo.setChangePct(changeAmount.divide(latest.getPrevClose(), 6, RoundingMode.HALF_UP));
    }

    private BigDecimal calculateMa(List<QuantDailyQuoteEntity> descHistory, int period) {
        if (descHistory == null || descHistory.size() < period) {
            return null;
        }
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        for (QuantDailyQuoteEntity item : descHistory) {
            if (item.getClosePrice() == null) {
                return null;
            }
            sum = sum.add(item.getClosePrice());
            count++;
            if (count >= period) {
                break;
            }
        }
        return count < period ? null : sum.divide(BigDecimal.valueOf(period), 4, RoundingMode.HALF_UP);
    }

    private String resolveFallbackTrendStatus(BigDecimal price, BigDecimal ma26, BigDecimal ma60) {
        if (price == null) {
            return "行情暂不可用";
        }
        if (ma60 != null && price.compareTo(ma60) < 0) {
            return "高风险";
        }
        if (ma26 != null && price.compareTo(ma26) < 0) {
            return "减仓观察";
        }
        return "收盘参考";
    }
    /**
     * 查询当前用户全部自选股票，不触发行情请求。
     *
     * <p>同一股票存在于多个分组时只返回一次，并保留排序靠前的分组信息。
     * ETF不属于公司主体，因而不进入个股研究的默认标的列表。</p>
     */
    public ResponseDTO<List<WatchlistSecurityVO>> listSecurities() {
        Long employeeId = currentEmployeeId();
        List<QuantWatchlistGroupEntity> groups = groupDao.selectList(
                new LambdaQueryWrapper<QuantWatchlistGroupEntity>()
                        .eq(QuantWatchlistGroupEntity::getEmployeeId, employeeId)
                        .eq(QuantWatchlistGroupEntity::getDeletedFlag, false)
                        .orderByAsc(QuantWatchlistGroupEntity::getSort)
                        .orderByAsc(QuantWatchlistGroupEntity::getGroupId));
        if (groups.isEmpty()) {
            return ResponseDTO.ok(Collections.emptyList());
        }
        List<Long> groupIds = groups.stream().map(QuantWatchlistGroupEntity::getGroupId)
                .collect(Collectors.toList());
        Map<Long, QuantWatchlistGroupEntity> groupMap = groups.stream().collect(Collectors.toMap(
                QuantWatchlistGroupEntity::getGroupId, Function.identity()));
        List<QuantWatchlistItemEntity> items = itemDao.selectList(
                new LambdaQueryWrapper<QuantWatchlistItemEntity>()
                        .in(QuantWatchlistItemEntity::getGroupId, groupIds)
                        .orderByAsc(QuantWatchlistItemEntity::getSort)
                        .orderByAsc(QuantWatchlistItemEntity::getItemId));
        if (items.isEmpty()) {
            return ResponseDTO.ok(Collections.emptyList());
        }
        List<Long> securityIds = items.stream().map(QuantWatchlistItemEntity::getSecurityId)
                .distinct().collect(Collectors.toList());
        Map<Long, QuantSecurityEntity> securityMap = marketService.getSecurities(securityIds).stream()
                .collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, Function.identity()));
        Map<Long, WatchlistSecurityVO> result = new LinkedHashMap<>();
        for (QuantWatchlistItemEntity item : items) {
            QuantSecurityEntity security = securityMap.get(item.getSecurityId());
            if (security == null || !"STOCK".equalsIgnoreCase(security.getSecurityType())
                    || result.containsKey(item.getSecurityId())) {
                continue;
            }
            QuantWatchlistGroupEntity group = groupMap.get(item.getGroupId());
            WatchlistSecurityVO vo = new WatchlistSecurityVO();
            vo.setGroupId(item.getGroupId());
            vo.setGroupName(group == null ? null : group.getGroupName());
            vo.setSecurityId(security.getSecurityId());
            vo.setSymbol(security.getSymbol());
            vo.setSecurityName(security.getSecurityName());
            vo.setSecurityType(security.getSecurityType());
            result.put(security.getSecurityId(), vo);
        }
        return ResponseDTO.ok(new ArrayList<>(result.values()));
    }
    public List<Long> getGroupSecurityIds(Long groupId) {
        getOwnedGroup(groupId);
        return itemDao.selectList(new LambdaQueryWrapper<QuantWatchlistItemEntity>()
                        .eq(QuantWatchlistItemEntity::getGroupId, groupId))
                .stream().map(QuantWatchlistItemEntity::getSecurityId).collect(Collectors.toList());
    }

    public QuantWatchlistGroupEntity getOwnedGroup(Long groupId) {
        QuantWatchlistGroupEntity entity = groupDao.selectOne(new LambdaQueryWrapper<QuantWatchlistGroupEntity>()
                .eq(QuantWatchlistGroupEntity::getGroupId, groupId)
                .eq(QuantWatchlistGroupEntity::getEmployeeId, currentEmployeeId())
                .eq(QuantWatchlistGroupEntity::getDeletedFlag, false));
        if (entity == null) {
            throw new BusinessException("自选分组不存在或无权访问");
        }
        return entity;
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) {
            throw new BusinessException("无法获取当前登录用户");
        }
        return employeeId;
    }
}


