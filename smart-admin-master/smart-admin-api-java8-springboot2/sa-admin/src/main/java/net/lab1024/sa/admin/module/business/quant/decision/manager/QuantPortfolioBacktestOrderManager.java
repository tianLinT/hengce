package net.lab1024.sa.admin.module.business.quant.decision.manager;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioBacktestOrderDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestOrderEntity;
import org.springframework.stereotype.Service;

/**
 * 组合回测订单批量持久化管理器。
 */
@Service
public class QuantPortfolioBacktestOrderManager
        extends ServiceImpl<QuantPortfolioBacktestOrderDao, QuantPortfolioBacktestOrderEntity> {
}
