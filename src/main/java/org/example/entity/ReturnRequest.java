package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("return_requests")
public class ReturnRequest {

    @TableId(type = IdType.AUTO)
    private Long id;

    // 数据库中 order_id 有唯一约束：一个订单只能申请一次退货。
    private Long orderId;

    private String reason;

    // PENDING / APPROVED / REJECTED / COMPLETED
    private String status;

    // 卖家的审核说明，拒绝时必填。
    private String decisionReason;

    private LocalDateTime requestedAt;
    private LocalDateTime reviewedAt;
    private LocalDateTime completedAt;
}