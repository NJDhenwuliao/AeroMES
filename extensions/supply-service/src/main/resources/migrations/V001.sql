CREATE TABLE warehouse(code varchar(40) PRIMARY KEY,name varchar(100) NOT NULL,workshop varchar(60) NOT NULL);
INSERT INTO warehouse VALUES('EXT-WH-W03','扩展机加供料仓','W03 机加车间'),('EXT-WH-W02','扩展隔离演示仓','W02 装配车间');
CREATE TABLE material(code varchar(40) PRIMARY KEY,name varchar(120) NOT NULL,unit varchar(10) NOT NULL,created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE requirement(
 id uuid PRIMARY KEY,wo_no varchar(60) NOT NULL,material_code varchar(40) NOT NULL REFERENCES material(code),warehouse_code varchar(40) NOT NULL REFERENCES warehouse(code),workshop varchar(60) NOT NULL,
 quantity numeric(18,4) NOT NULL CHECK(quantity>0),status varchar(20) NOT NULL CHECK(status IN('DRAFT','APPROVED','CANCELLED')),
 source_snapshot jsonb NOT NULL,quoted_at timestamptz NOT NULL DEFAULT now(),reason varchar(500) NOT NULL,
 created_by bigint NOT NULL,approved_by bigint,version bigint NOT NULL DEFAULT 0,created_at timestamptz NOT NULL DEFAULT now(),UNIQUE(wo_no,material_code)
);
CREATE TABLE replenish_order(
 id uuid PRIMARY KEY,warehouse_code varchar(40) NOT NULL REFERENCES warehouse(code),supplier varchar(100) NOT NULL,expected_date date NOT NULL,
 status varchar(20) NOT NULL CHECK(status IN('DRAFT','APPROVED','RECEIVING','RECEIVED','CANCELLED')),created_by bigint NOT NULL,approved_by bigint,
 version bigint NOT NULL DEFAULT 0,created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE replenish_line(id uuid PRIMARY KEY,order_id uuid NOT NULL REFERENCES replenish_order(id),material_code varchar(40) NOT NULL REFERENCES material(code),quantity numeric(18,4) NOT NULL CHECK(quantity>0),received_qty numeric(18,4) NOT NULL DEFAULT 0 CHECK(received_qty>=0 AND received_qty<=quantity),UNIQUE(order_id,material_code));
CREATE TABLE receipt(id uuid PRIMARY KEY,order_id uuid NOT NULL REFERENCES replenish_order(id),actor_id bigint NOT NULL,created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE receipt_line(id uuid PRIMARY KEY,receipt_id uuid NOT NULL REFERENCES receipt(id),plan_line_id uuid NOT NULL REFERENCES replenish_line(id),quantity numeric(18,4) NOT NULL CHECK(quantity>0));
CREATE TABLE material_lot(
 id uuid PRIMARY KEY,receipt_line_id uuid NOT NULL UNIQUE REFERENCES receipt_line(id),material_code varchar(40) NOT NULL REFERENCES material(code),warehouse_code varchar(40) NOT NULL REFERENCES warehouse(code),
 supplier varchar(100) NOT NULL,supplier_lot varchar(60) NOT NULL,location varchar(40) NOT NULL,quantity numeric(18,4) NOT NULL CHECK(quantity>0),expires_on date,
 frozen boolean NOT NULL DEFAULT false,freeze_reason varchar(500),version bigint NOT NULL DEFAULT 0,received_at timestamptz NOT NULL DEFAULT now(),inspected_at timestamptz
);
CREATE INDEX ix_lot_candidates ON material_lot(material_code,warehouse_code,expires_on,inspected_at,id);
CREATE INDEX ix_lot_supplier ON material_lot(supplier,supplier_lot,material_code);
CREATE TABLE quality_disposition(id uuid PRIMARY KEY,lot_id uuid NOT NULL UNIQUE REFERENCES material_lot(id),pass_qty numeric(18,4) NOT NULL CHECK(pass_qty>=0),fail_qty numeric(18,4) NOT NULL CHECK(fail_qty>=0),inspector_id bigint NOT NULL,reason varchar(500) NOT NULL,created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE stock_balance(
 id uuid PRIMARY KEY,lot_id uuid NOT NULL REFERENCES material_lot(id),quality_state varchar(16) NOT NULL CHECK(quality_state IN('WAITING','PASSED','FAILED')),
 on_hand_qty numeric(18,4) NOT NULL DEFAULT 0 CHECK(on_hand_qty>=0),reserved_qty numeric(18,4) NOT NULL DEFAULT 0 CHECK(reserved_qty>=0 AND reserved_qty<=on_hand_qty),version bigint NOT NULL DEFAULT 0,
 UNIQUE(lot_id,quality_state),CHECK(quality_state='PASSED' OR reserved_qty=0)
);
CREATE TABLE reservation(
 id uuid PRIMARY KEY,requirement_id uuid NOT NULL REFERENCES requirement(id),requested_qty numeric(18,4) NOT NULL CHECK(requested_qty>0),allocated_qty numeric(18,4) NOT NULL CHECK(allocated_qty>0 AND allocated_qty<=requested_qty),
 status varchar(20) NOT NULL CHECK(status IN('HELD','COMMITTED','CLOSED','CANCELLED','EXPIRED')),expires_at timestamptz,actor_id bigint NOT NULL,version bigint NOT NULL DEFAULT 0,created_at timestamptz NOT NULL DEFAULT now(),CHECK((status<>'HELD') OR expires_at IS NOT NULL)
);
CREATE INDEX ix_reservation_requirement ON reservation(requirement_id,created_at DESC,id DESC);
CREATE INDEX ix_reservation_expiry ON reservation(expires_at) WHERE status='HELD';
CREATE TABLE reservation_line(
 id uuid PRIMARY KEY,reservation_id uuid NOT NULL REFERENCES reservation(id),balance_id uuid NOT NULL REFERENCES stock_balance(id),quantity numeric(18,4) NOT NULL CHECK(quantity>0),
 issued_qty numeric(18,4) NOT NULL DEFAULT 0 CHECK(issued_qty>=0),released_qty numeric(18,4) NOT NULL DEFAULT 0 CHECK(released_qty>=0),CHECK(issued_qty+released_qty<=quantity),UNIQUE(reservation_id,balance_id)
);
CREATE TABLE material_issue(id uuid PRIMARY KEY,reservation_id uuid NOT NULL REFERENCES reservation(id),actor_id bigint NOT NULL,created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE issue_line(id uuid PRIMARY KEY,issue_id uuid NOT NULL REFERENCES material_issue(id),reservation_line_id uuid NOT NULL REFERENCES reservation_line(id),quantity numeric(18,4) NOT NULL CHECK(quantity>0),UNIQUE(issue_id,reservation_line_id));
CREATE TABLE business_command(
 id uuid PRIMARY KEY,actor_id bigint NOT NULL,actor_scope varchar(60),command_type varchar(60) NOT NULL,payload_hash varchar(64) NOT NULL,
 status varchar(16) NOT NULL CHECK(status IN('APPLIED','REJECTED')),result jsonb,http_status integer NOT NULL DEFAULT 200,error_code varchar(40),created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE stock_ledger(
 id uuid PRIMARY KEY,command_id uuid REFERENCES business_command(id),balance_id uuid NOT NULL REFERENCES stock_balance(id),ref_id uuid NOT NULL,action varchar(30) NOT NULL,
 physical_delta numeric(18,4) NOT NULL,reserved_delta numeric(18,4) NOT NULL,actor_id bigint NOT NULL,created_at timestamptz NOT NULL DEFAULT now(),UNIQUE(command_id,balance_id,action,ref_id)
);
CREATE INDEX ix_ledger_balance ON stock_ledger(balance_id,created_at,id);
CREATE TABLE audit_action(id uuid PRIMARY KEY,command_id uuid REFERENCES business_command(id),subject_type varchar(30) NOT NULL,subject_id uuid NOT NULL,action varchar(40) NOT NULL,reason varchar(500) NOT NULL,actor_id bigint NOT NULL,created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE outbox_event(id uuid PRIMARY KEY,aggregate_type varchar(30) NOT NULL,aggregate_id uuid NOT NULL,aggregate_version bigint NOT NULL,event_type varchar(50) NOT NULL,payload jsonb NOT NULL,created_at timestamptz NOT NULL DEFAULT now(),published_at timestamptz,UNIQUE(aggregate_type,aggregate_id,aggregate_version,event_type));
CREATE TABLE supply_alert(id uuid PRIMARY KEY,lot_id uuid NOT NULL UNIQUE REFERENCES material_lot(id),kind varchar(30) NOT NULL,status varchar(20) NOT NULL,reason varchar(500) NOT NULL,version bigint NOT NULL DEFAULT 0,created_at timestamptz NOT NULL DEFAULT now(),updated_at timestamptz NOT NULL DEFAULT now());
