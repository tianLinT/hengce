package net.lab1024.sa.admin.module.business.quant.decision.manager;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioBacktestHoldingDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestHoldingEntity;
import org.springframework.stereotype.Service;

/**
 * 组合回测每日持仓批量持久化管理器。
 */
@Service
public class QuantPortfolioBacktestHoldingManager
        extends ServiceImpl<QuantPortfolioBacktestHoldingDao, QuantPortfolioBacktestHoldingEntity> {
}
