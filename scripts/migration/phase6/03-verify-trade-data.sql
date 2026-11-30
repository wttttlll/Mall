SELECT 'cart_item' t,(SELECT COUNT(*) FROM mallagent.cart_item) s,(SELECT COUNT(*) FROM mall_trade.cart_item) d,(SELECT COUNT(*) FROM mallagent.cart_item)-(SELECT COUNT(*) FROM mall_trade.cart_item) diff
UNION ALL SELECT 'order_info',(SELECT COUNT(*) FROM mallagent.order_info),(SELECT COUNT(*) FROM mall_trade.order_info),(SELECT COUNT(*) FROM mallagent.order_info)-(SELECT COUNT(*) FROM mall_trade.order_info)
UNION ALL SELECT 'order_item',(SELECT COUNT(*) FROM mallagent.order_item),(SELECT COUNT(*) FROM mall_trade.order_item),(SELECT COUNT(*) FROM mallagent.order_item)-(SELECT COUNT(*) FROM mall_trade.order_item)
UNION ALL SELECT 'intent',(SELECT COUNT(*) FROM mallagent.order_creation_intent),(SELECT COUNT(*) FROM mall_trade.order_creation_intent),(SELECT COUNT(*) FROM mallagent.order_creation_intent)-(SELECT COUNT(*) FROM mall_trade.order_creation_intent)
UNION ALL SELECT 'outbox',(SELECT COUNT(*) FROM mallagent.outbox_event),(SELECT COUNT(*) FROM mall_trade.outbox_event),(SELECT COUNT(*) FROM mallagent.outbox_event)-(SELECT COUNT(*) FROM mall_trade.outbox_event);
SELECT 'amount_diff' c,(SELECT COALESCE(SUM(total_amount),0) FROM mallagent.order_info)-(SELECT COALESCE(SUM(total_amount),0) FROM mall_trade.order_info) diff
UNION ALL SELECT 'locked_order_missing',COUNT(*) FROM mallagent.order_info o LEFT JOIN mall_trade.order_info t ON t.id=o.id WHERE t.id IS NULL;
