package net.lab1024.sa.admin.module.business.quant.watchlist.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.form.WatchlistGroupSaveForm;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.form.WatchlistItemAddForm;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo.WatchlistGroupVO;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo.WatchlistQuoteVO;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo.WatchlistSecurityVO;
import net.lab1024.sa.admin.module.business.quant.watchlist.service.QuantWatchlistService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import javax.validation.Valid;
import java.util.List;

@RestController
@RequestMapping("/quant/watchlist")
@Tag(name = "量化系统-我的自选")
public class QuantWatchlistController {

    @Resource
    private QuantWatchlistService watchlistService;

    @GetMapping("/group/list")
    @Operation(summary = "查询自选分组", description = "返回当前用户的全部有效自选分组及分组内标的数量。")
    @SaCheckPermission("quant:watchlist:query")
    public ResponseDTO<List<WatchlistGroupVO>> listGroups() {
        return watchlistService.listGroups();
    }

    @GetMapping("/security/list")
    @Operation(summary = "查询全部自选股票", description = "返回当前用户去重后的自选股票摘要，不请求实时行情，供个股研究等页面选择标的。")
    @SaCheckPermission("quant:watchlist:query")
    public ResponseDTO<List<WatchlistSecurityVO>> listSecurities() {
        return watchlistService.listSecurities();
    }
    @PostMapping("/group/save")
    @Operation(summary = "新增或编辑自选分组", description = "创建新分组或修改当前用户已有分组的名称、排序和备注。")
    @SaCheckPermission("quant:watchlist:update")
    public ResponseDTO<String> saveGroup(@RequestBody @Valid WatchlistGroupSaveForm form) {
        return watchlistService.saveGroup(form);
    }

    @GetMapping("/group/delete/{groupId}")
    @Operation(summary = "删除自选分组", description = "软删除当前用户拥有的分组，并清理其下自选条目。")
    @SaCheckPermission("quant:watchlist:update")
    public ResponseDTO<String> deleteGroup(@PathVariable Long groupId) {
        return watchlistService.deleteGroup(groupId);
    }

    @PostMapping("/item/add")
    @Operation(summary = "添加自选标的", description = "将一只股票或ETF加入指定分组，同一分组不会重复添加同一标的。")
    @SaCheckPermission("quant:watchlist:update")
    public ResponseDTO<String> addItem(@RequestBody @Valid WatchlistItemAddForm form) {
        return watchlistService.addItem(form);
    }

    @GetMapping("/item/delete/{itemId}")
    @Operation(summary = "移除自选标的", description = "从当前用户的自选分组中移除指定条目。")
    @SaCheckPermission("quant:watchlist:update")
    public ResponseDTO<String> deleteItem(@PathVariable Long itemId) {
        return watchlistService.deleteItem(itemId);
    }

    @GetMapping("/quotes/{groupId}")
    @Operation(summary = "查询自选实时行情", description = "返回指定分组的行情快照；forceRefresh=true时跳过短期缓存并请求数据源。")
    @SaCheckPermission("quant:watchlist:query")
    public ResponseDTO<List<WatchlistQuoteVO>> quotes(@PathVariable Long groupId,
                                                       @RequestParam(defaultValue = "false") boolean forceRefresh) {
        return watchlistService.getQuotes(groupId, forceRefresh);
    }
}
