package com.aeromes.common.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ 通用配置
 * <p>
 * 三个业务交换机（5.5 节）全部在这一处声明，含各自的死信交换机与死信队列。
 * 之所以用 Declarables 一次性声明，是因为依赖 RabbitListener 自动建队列时
 * 死信参数（x-dead-letter-exchange）容易丢，消息失败后无处可去。
 * <p>
 * 交换机与路由键：
 * <pre>
 *   aero.operation  operation.reported            process -> labor / board
 *   aero.material   material.issued               material -> order / board
 *   aero.alert      alert.raised / alert.escalated board -> order
 * </pre>
 */
@Slf4j
@Configuration
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "aero.messaging.enabled", havingValue = "true")
@ConditionalOnClass(name = "org.springframework.amqp.rabbit.core.RabbitTemplate")
@ConditionalOnBean(type = "org.springframework.amqp.rabbit.connection.ConnectionFactory")
public class RabbitConfig {

    /* ---------- 交换机名 ---------- */
    public static final String EX_OPERATION = "aero.operation";
    public static final String EX_MATERIAL = "aero.material";
    public static final String EX_ALERT = "aero.alert";
    public static final String EX_DLX = "aero.dlx";

    /* ---------- 路由键 ---------- */
    public static final String RK_OPERATION_REPORTED = "operation.reported";
    public static final String RK_MATERIAL_ISSUED = "material.issued";
    public static final String RK_ALERT_RAISED = "alert.raised";
    public static final String RK_ALERT_ESCALATED = "alert.escalated";
    public static final String RK_DLQ = "dlq";

    /* ---------- 队列名 ---------- */
    public static final String Q_OPERATION_LABOR = "aero.operation.labor";
    public static final String Q_OPERATION_BOARD = "aero.operation.board";
    public static final String Q_MATERIAL_ORDER = "aero.material.order";
    public static final String Q_MATERIAL_BOARD = "aero.material.board";
    public static final String Q_ALERT_ORDER = "aero.alert.order";
    public static final String Q_ALERT_BOARD = "aero.alert.board";
    public static final String Q_DEAD_LETTER = "aero.dead.letter";

    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         MessageConverter jsonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter);
        // 发送失败时回调打印，便于排查
        template.setConfirmCallback((correlation, ack, cause) -> {
            if (!ack) {
                log.error("消息投递到交换机失败：{}", cause);
            }
        });
        return template;
    }

    /**
     * 一次性声明全部交换机、队列、绑定。
     * durable = true，autoDelete = false，重启后依然存在。
     */
    @Bean
    public Declarables rabbitDeclarables() {
        DirectExchange exOperation = new DirectExchange(EX_OPERATION, true, false);
        DirectExchange exMaterial = new DirectExchange(EX_MATERIAL, true, false);
        DirectExchange exAlert = new DirectExchange(EX_ALERT, true, false);
        DirectExchange exDlx = new DirectExchange(EX_DLX, true, false);

        Queue qOpLabor = QueueBuilder.durable(Q_OPERATION_LABOR)
                .deadLetterExchange(EX_DLX).deadLetterRoutingKey(RK_DLQ).build();
        Queue qOpBoard = QueueBuilder.durable(Q_OPERATION_BOARD)
                .deadLetterExchange(EX_DLX).deadLetterRoutingKey(RK_DLQ).build();
        Queue qMatOrder = QueueBuilder.durable(Q_MATERIAL_ORDER)
                .deadLetterExchange(EX_DLX).deadLetterRoutingKey(RK_DLQ).build();
        Queue qMatBoard = QueueBuilder.durable(Q_MATERIAL_BOARD)
                .deadLetterExchange(EX_DLX).deadLetterRoutingKey(RK_DLQ).build();
        Queue qAlertOrder = QueueBuilder.durable(Q_ALERT_ORDER)
                .deadLetterExchange(EX_DLX).deadLetterRoutingKey(RK_DLQ).build();
        Queue qAlertBoard = QueueBuilder.durable(Q_ALERT_BOARD)
                .deadLetterExchange(EX_DLX).deadLetterRoutingKey(RK_DLQ).build();
        Queue qDlq = QueueBuilder.durable(Q_DEAD_LETTER).build();

        Binding b1 = BindingBuilder.bind(qOpLabor).to(exOperation).with(RK_OPERATION_REPORTED);
        Binding b2 = BindingBuilder.bind(qOpBoard).to(exOperation).with(RK_OPERATION_REPORTED);
        Binding b3 = BindingBuilder.bind(qMatOrder).to(exMaterial).with(RK_MATERIAL_ISSUED);
        Binding b4 = BindingBuilder.bind(qMatBoard).to(exMaterial).with(RK_MATERIAL_ISSUED);
        Binding b5 = BindingBuilder.bind(qAlertOrder).to(exAlert).with(RK_ALERT_RAISED);
        Binding b6 = BindingBuilder.bind(qAlertOrder).to(exAlert).with(RK_ALERT_ESCALATED);
        Binding b7 = BindingBuilder.bind(qAlertBoard).to(exAlert).with(RK_ALERT_RAISED);
        Binding b8 = BindingBuilder.bind(qAlertBoard).to(exAlert).with(RK_ALERT_ESCALATED);
        Binding b9 = BindingBuilder.bind(qDlq).to(exDlx).with(RK_DLQ);

        return new Declarables(exOperation, exMaterial, exAlert, exDlx,
                qOpLabor, qOpBoard, qMatOrder, qMatBoard, qAlertOrder, qAlertBoard, qDlq,
                b1, b2, b3, b4, b5, b6, b7, b8, b9);
    }
}
