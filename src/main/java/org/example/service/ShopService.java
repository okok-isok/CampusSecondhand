package org.example.service;
/** 查询审核通过卖家的公开店铺资料和交易统计。 */
public interface ShopService {
    java.util.Map<String,Object> get(Long sellerId);
}
