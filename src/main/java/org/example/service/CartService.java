package org.example.service;

import org.example.dto.CartDto;

public interface CartService {

    CartDto.CartResponse getCart(Long userId);

    CartDto.AddOutcome add(
            Long userId,
            Long productId,
            int quantity
    );

    CartDto.Item updateQuantity(
            Long userId,
            Long cartItemId,
            int quantity
    );

    void delete(
            Long userId,
            Long cartItemId
    );
}