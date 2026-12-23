-- Bộ hộ gia đình hư cấu, chỉ khởi tạo trên volume demo mới sau demo-data.sql.
SET NAMES utf8mb4;
SET time_zone = '+07:00';
START TRANSACTION;
CREATE TEMPORARY TABLE demo_check (ok TINYINT NOT NULL CHECK (ok = 1));
INSERT INTO demo_check SELECT @@hostname = 'bluemoon-demo-mysql' AND DATABASE() = 'bluemoon'
    AND (SELECT COUNT(*) FROM apartments) = 10 AND (SELECT COUNT(*) FROM payments) = 9
    AND (SELECT COUNT(*) FROM billing_periods) = 1;
SET @admin_id = (SELECT id FROM app_users WHERE username = 'admin');
SET @cashier = (SELECT id FROM app_users WHERE username = 'le.thu.ngan');

INSERT INTO apartments(code, household_code, area_m2, household_name, contact_phone, move_in_date, occupancy_status) VALUES
    ('A110','HK-A110',55,'Tạ Hải Nhung','0967432581','2025-05-25','RENTED'),
    ('A613','HK-A613',85,'Huỳnh Thái Dũng','0835627419','2026-02-15','RENTED'),
    ('C512','HK-C512',91.5,'Lê Mỹ Dung','0378146259','2021-06-06','OCCUPIED');
UPDATE apartments SET location = CONCAT('Tòa ', LEFT(code,1), ', tầng ', SUBSTRING(code,2,CHAR_LENGTH(code)-3), ', căn ', RIGHT(code,2)),
    household_move_in_date = IF(active, move_in_date, NULL), created_at = move_in_date, updated_at = move_in_date;

CREATE TEMPORARY TABLE demo_person (
    code VARCHAR(20), full_name VARCHAR(50), born DATE, gender VARCHAR(6), relation VARCHAR(10), arrived DATE
);
INSERT INTO demo_person VALUES
    ('A110','Tạ Hải Nhung','1997-01-03','FEMALE','HEAD','2025-05-25'),
    ('A110','Huỳnh Minh Nhi','2000-02-26','FEMALE','TENANT','2025-05-25'),
    ('A110','Trịnh Thu Phương','1999-08-17','FEMALE','TENANT','2025-10-01'),
    ('A407','Phạm Hải Đăng','2018-07-05','MALE','CHILD','2023-01-10'),
    ('A508','Đỗ Quang Lâm','1984-12-02','MALE','HUSBAND','2021-11-03'),
    ('A613','Huỳnh Thái Dũng','1978-02-24','MALE','HEAD','2026-02-15'),
    ('A613','Cao Mỹ Hương','1979-05-17','FEMALE','WIFE','2026-02-15'),
    ('A613','Huỳnh Xuân Vinh','2009-12-08','MALE','CHILD','2026-02-15'),
    ('A613','Huỳnh Mỹ Hân','2012-04-12','FEMALE','CHILD','2026-02-15'),
    ('B703','Đinh Nhật Minh','1991-06-08','MALE','HUSBAND','2024-06-01'),
    ('B703','Đinh Mai Anh','2020-03-29','FEMALE','CHILD','2024-06-01'),
    ('B809','Đào Thu Hạnh','1979-01-24','FEMALE','WIFE','2022-09-18'),
    ('C512','Lê Mỹ Dung','1992-04-22','FEMALE','HEAD','2021-06-06'),
    ('C512','Lê Xuân Toàn','1993-05-19','MALE','HUSBAND','2021-06-06'),
    ('C512','Lê Phương Ly','2019-10-28','FEMALE','CHILD','2021-06-06'),
    ('C512','Lê Bảo Quang','2024-11-22','MALE','CHILD','2024-11-28');
INSERT INTO residents(apartment_id, full_name, date_of_birth, gender, relationship, move_in_date)
SELECT a.id, p.full_name, p.born, p.gender, p.relation, p.arrived FROM demo_person p JOIN apartments a ON a.code=p.code;
-- Số định danh tổng hợp theo nơi đăng ký, thế kỷ, giới tính và năm sinh. Trẻ em cũng có số định danh.
UPDATE residents SET created_at = move_in_date, national_id = CONCAT(
    ELT(1+MOD(apartment_id,6),'001','031','034','019','036','038'),
    IF(YEAR(date_of_birth)<2000,0,2)+(gender='FEMALE'), DATE_FORMAT(date_of_birth,'%y'),
    LPAD(MOD(5171*id+700013,1000000),6,'0'));
UPDATE residence_changes SET recorded_at = start_date;
INSERT INTO residence_changes(resident_id, status, start_date, reason, recorded_by, recorded_at)
SELECT r.id, IF(a.occupancy_status='RENTED','TEMPORARY_RESIDENCE','PERMANENT_RESIDENCE'), r.move_in_date,
       IF(a.occupancy_status='RENTED','Đăng ký tạm trú theo hợp đồng thuê','Đăng ký thường trú cùng gia đình'),
       @admin_id, r.move_in_date
FROM residents r JOIN apartments a ON a.id=r.apartment_id
WHERE NOT EXISTS (SELECT 1 FROM residence_changes rc WHERE rc.resident_id=r.id AND rc.status<>'TEMPORARY_ABSENCE');
INSERT INTO residence_changes(resident_id,status,start_date,end_date,reason,recorded_by,recorded_at)
SELECT r.id,'TEMPORARY_ABSENCE','2026-10-05','2026-10-10','Công tác tại chi nhánh miền Trung',@admin_id,'2026-10-04 15:30:00'
FROM residents r JOIN apartments a ON a.id=r.apartment_id WHERE a.code='A110' AND r.relationship='HEAD';

CREATE TEMPORARY TABLE demo_vehicle(code VARCHAR(20), kind VARCHAR(16), plate VARCHAR(20));
INSERT INTO demo_vehicle VALUES
    ('A101','MOTORCYCLE','29P1-58142'),('A110','MOTORCYCLE','29P1-54545'),('A110','MOTORCYCLE','29L2-47321'),
    ('A204','CAR','30L-68529'),('A204','MOTORCYCLE','29T1-68192'),('A305','MOTORCYCLE','29H1-35618'),
    ('A407','MOTORCYCLE','36B4-82619'),('A508','CAR','30K-62549'),('A508','MOTORCYCLE','29H2-48351'),
    ('A612','CAR','30H-61728'),('A612','MOTORCYCLE','29Y3-78162'),('A613','MOTORCYCLE','29D2-16592'),
    ('B703','CAR','30G-31928'),('B809','MOTORCYCLE','29V2-43726'),('C512','MOTORCYCLE','29V1-62647'),
    ('C512','CAR','30L-26493'),('C1002','MOTORCYCLE','29X1-46239');
UPDATE vehicles SET registered_at=registered_from;
INSERT INTO vehicles(apartment_id,vehicle_type,license_plate,registered_by,registered_at,registered_from)
SELECT a.id,v.kind,v.plate,@admin_id,DATE_ADD(a.move_in_date, INTERVAL 7 DAY),DATE_ADD(a.move_in_date, INTERVAL 7 DAY)
FROM demo_vehicle v JOIN apartments a ON a.code=v.code;

-- Ba kỳ có đủ hóa đơn, phí theo diện tích và số ngày gửi xe. Giữ các phiếu đã có của tháng 11.
-- Tháng 12 chưa phát hành, chỉ có hóa đơn tiện ích chờ lập kỳ để thực hành tạo và xóa kỳ thu.
UPDATE fee_types SET created_at='2025-12-15 08:30:00';
UPDATE fee_rates SET created_at='2025-12-15 09:00:00';
UPDATE billing_periods SET created_at=TIMESTAMP(issue_date,'08:00:00');
INSERT INTO billing_periods(period_year,period_month,issue_date,due_date,created_by,created_at) VALUES
    (2026,9,'2026-09-01','2026-09-15',@cashier,'2026-09-01 08:00:00'),
    (2026,10,'2026-10-01','2026-10-15',@cashier,'2026-10-01 08:00:00');
UPDATE utility_bills SET provider=CASE utility_type WHEN 'ELECTRICITY' THEN 'EVN Hà Nội'
    WHEN 'WATER' THEN 'Nước sạch Hà Nội' ELSE provider END,
    created_at='2026-11-30 16:00:00', updated_at='2026-11-30 16:00:00';
INSERT INTO utility_bills(period_year,period_month,apartment_id,utility_type,amount,provider,reference,recorded_by,created_at,updated_at)
SELECT 2026,p.period_month,a.id,s.kind,
       CASE s.kind WHEN 'ELECTRICITY' THEN 1000*(80+85*h.members+MOD(a.id*59+p.period_month*37,157)+IF(p.period_month=9,116,0))
            WHEN 'WATER' THEN 1000*(20+32*h.members+MOD(a.id*23+p.period_month*9,46))
            ELSE IF(a.area_m2<70,180000,250000) END,
       s.provider,CONCAT(s.prefix,'-',DATE_FORMAT(p.issue_date,'%y%m'),'-',a.code),@cashier,
       DATE_SUB(p.issue_date,INTERVAL 1 DAY),DATE_SUB(p.issue_date,INTERVAL 1 DAY)
FROM apartments a JOIN (SELECT apartment_id,COUNT(*) members FROM residents GROUP BY apartment_id) h ON h.apartment_id=a.id
CROSS JOIN (SELECT 9 period_month,'2026-09-01' issue_date UNION ALL SELECT 10,'2026-10-01'
    UNION ALL SELECT 11,'2026-11-01' UNION ALL SELECT 12,'2026-12-01') p
CROSS JOIN (SELECT 'ELECTRICITY' kind,'EVN Hà Nội' provider,'EVN' prefix
    UNION ALL SELECT 'WATER','Nước sạch Hà Nội','WATER' UNION ALL SELECT 'INTERNET','VNPT','NET') s
WHERE NOT EXISTS (SELECT 1 FROM utility_bills b WHERE b.apartment_id=a.id AND b.utility_type=s.kind
                  AND b.period_year=2026 AND b.period_month=p.period_month);

CREATE TEMPORARY TABLE demo_parking AS
SELECT p.id period_id,v.apartment_id,v.vehicle_type,COUNT(*) vehicles,
       SUM(DATEDIFF(LEAST(COALESCE(v.stopped_on,DATE_ADD(p.issue_date,INTERVAL 1 MONTH)),DATE_ADD(p.issue_date,INTERVAL 1 MONTH)),
                    GREATEST(v.registered_from,p.issue_date))) days_parked
FROM billing_periods p JOIN vehicles v ON v.registered_from<DATE_ADD(p.issue_date,INTERVAL 1 MONTH)
    AND (v.stopped_on IS NULL OR v.stopped_on>p.issue_date)
GROUP BY p.id,v.apartment_id,v.vehicle_type;
UPDATE charges SET created_at='2026-11-01 08:00:00';
INSERT INTO charges(billing_period_id,apartment_id,fee_type_id,apartment_code_snapshot,household_name_snapshot,
                    calculation_basis_snapshot,quantity_snapshot,unit_price_snapshot,vehicle_days_snapshot,amount,created_at)
SELECT p.id,a.id,f.id,a.code,a.household_name,f.calculation_basis,
       IF(f.calculation_basis='PER_M2',a.area_m2,COALESCE(v.vehicles,0)),r.unit_price,
       IF(f.calculation_basis='PER_M2',NULL,COALESCE(v.days_parked,0)),
       ROUND(IF(f.calculation_basis='PER_M2',a.area_m2*r.unit_price,r.unit_price*COALESCE(v.days_parked,0)/DAY(LAST_DAY(p.issue_date)))),
       TIMESTAMP(p.issue_date,'08:00:00')
FROM billing_periods p JOIN apartments a ON a.active JOIN fee_types f ON f.active AND f.required
JOIN fee_rates r ON r.fee_type_id=f.id AND r.effective_from='2026-01-01'
LEFT JOIN demo_parking v ON v.period_id=p.id AND v.apartment_id=a.id AND f.calculation_basis=CONCAT('PER_',v.vehicle_type)
WHERE NOT EXISTS (SELECT 1 FROM charges old WHERE old.apartment_id=a.id AND old.billing_period_id=p.id AND old.fee_type_id=f.id);
INSERT INTO charges(billing_period_id,apartment_id,fee_type_id,apartment_code_snapshot,household_name_snapshot,
                    calculation_basis_snapshot,quantity_snapshot,unit_price_snapshot,amount,created_at)
SELECT p.id,a.id,f.id,a.code,a.household_name,'EXTERNAL_BILL',1,b.amount,b.amount,TIMESTAMP(p.issue_date,'08:00:00')
FROM utility_bills b JOIN billing_periods p ON p.period_year=b.period_year AND p.period_month=b.period_month
JOIN apartments a ON a.id=b.apartment_id JOIN fee_types f ON f.code=CONCAT('UTILITY_',b.utility_type);
COMMIT;
