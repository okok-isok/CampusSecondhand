package org.example.controller;
import org.example.service.ShopService;
import org.springframework.web.bind.annotation.*;
// 公开店铺查询入口；Service 过滤已删除、未审核通过或不属于卖家角色的账号。
@RestController
public class ShopController {
    private final ShopService shops;
    public ShopController(ShopService shops) { this.shops=shops; }
    @GetMapping("/shops/{sellerId}")
    public java.util.Map<String,Object> get(@PathVariable Long sellerId) { return shops.get(sellerId); }
}
