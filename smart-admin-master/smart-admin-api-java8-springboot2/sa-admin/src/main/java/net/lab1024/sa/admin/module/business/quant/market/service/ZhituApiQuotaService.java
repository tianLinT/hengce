package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.config.ZhituApiConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantExternalApiUsageDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantExternalApiUsageEntity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Service
public class ZhituApiQuotaService {

    private static final String PROVIDER = "ZHITU";

    @Resource
    private QuantExternalApiUsageDao usageDao;
    @Resource
    private ZhituApiConfig config;

    @Transactional(rollbackFor = Exception.class)
    public synchronized int consume() {
        LocalDate today = LocalDate.now();
        QuantExternalApiUsageEntity usage = find(today);
        if (usage == null) {
            usage = new QuantExternalApiUsageEntity();
            usage.setProvider(PROVIDER);
            usage.setUsageDate(today);
            usage.setRequestCount(1);
            usage.setUpdateTime(LocalDateTime.now());
            usageDao.insert(usage);
            return 1;
        }
        int count = usage.getRequestCount() == null ? 0 : usage.getRequestCount();
        if (count >= config.getDailyLimit()) {
            throw new BusinessException("知兔免费版今日" + config.getDailyLimit() + "次请求额度已用完，请明日再试");
        }
        usage.setRequestCount(count + 1);
        usage.setUpdateTime(LocalDateTime.now());
        usageDao.updateById(usage);
        return usage.getRequestCount();
    }

    public int usedToday() {
        QuantExternalApiUsageEntity usage = find(LocalDate.now());
        return usage == null || usage.getRequestCount() == null ? 0 : usage.getRequestCount();
    }

    /** 返回今日仍可使用的知兔请求次数。 */
    public int remainingToday() {
        return Math.max(0, config.getDailyLimit() - usedToday());
    }

    private QuantExternalApiUsageEntity find(LocalDate date) {
        return usageDao.selectOne(new LambdaQueryWrapper<QuantExternalApiUsageEntity>()
                .eq(QuantExternalApiUsageEntity::getProvider, PROVIDER)
                .eq(QuantExternalApiUsageEntity::getUsageDate, date)
                .last("LIMIT 1"));
    }
}
