package org.example.controller;
import org.example.service.ShopService;
import org.springframework.web.bind.annotation.*;
@RestController
public class ShopController {
    private final ShopService shops;
    public ShopController(ShopService shops) { this.shops=shops; }
    @GetMapping("/shops/{sellerId}")
    public java.util.Map<String,Object> get(@PathVariable Long sellerId) { return shops.get(sellerId); }
}
