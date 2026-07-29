package net.lab1024.sa.admin.module.business.quant.decision.manager;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioBacktestSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestSnapshotEntity;
import org.springframework.stereotype.Service;

/**
 * 组合回测每日净值快照批量持久化管理器。
 */
@Service
public class QuantPortfolioBacktestSnapshotManager
        extends ServiceImpl<QuantPortfolioBacktestSnapshotDao, QuantPortfolioBacktestSnapshotEntity> {
}
