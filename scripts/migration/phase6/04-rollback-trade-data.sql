REPLACE INTO mallagent.cart_item SELECT * FROM mall_trade.cart_item;
REPLACE INTO mallagent.cart_idempotency SELECT * FROM mall_trade.cart_idempotency;
REPLACE INTO mallagent.order_info SELECT * FROM mall_trade.order_info;
REPLACE INTO mallagent.order_item SELECT * FROM mall_trade.order_item;
REPLACE INTO mallagent.order_creation_intent SELECT * FROM mall_trade.order_creation_intent;
REPLACE INTO mallagent.outbox_event SELECT * FROM mall_trade.outbox_event;
