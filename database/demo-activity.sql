-- Lịch sử hoạt động hư cấu của các hộ BlueMoon, tháng 9–12/2026.
SET NAMES utf8mb4;
SET time_zone = '+07:00';
START TRANSACTION;
CREATE TEMPORARY TABLE demo_scope(ok TINYINT NOT NULL CHECK (ok=1));
INSERT INTO demo_scope SELECT @@hostname='bluemoon-demo-mysql' AND DATABASE()='bluemoon'
    AND (SELECT COUNT(*) FROM household_accounts)=28 AND (SELECT COUNT(*) FROM billing_periods)=4
    AND NOT EXISTS (SELECT 1 FROM community_polls);
SET @admin_id=(SELECT id FROM app_users WHERE username='admin');
SET @cashier=(SELECT id FROM app_users WHERE username='le.thu.ngan');
CREATE TEMPORARY TABLE demo_actor AS
SELECT u.id user_id,u.username,u.display_name,u.email,u.created_at,a.id apartment_id,a.code,
       COUNT(*) OVER(PARTITION BY a.id) AS adults,
       ROW_NUMBER() OVER(PARTITION BY a.id ORDER BY r.relationship='HEAD' DESC,u.username) AS member_no,
       ROW_NUMBER() OVER(ORDER BY a.code,u.username) AS seq
FROM app_users u JOIN household_accounts h ON h.user_id=u.id JOIN residents r ON r.id=h.resident_id
JOIN apartments a ON a.id=r.apartment_id AND a.id=u.apartment_id WHERE u.active;

-- Mỗi hộ có phiếu thu riêng cho từng khoản. Thành viên luân phiên nộp tiền.
UPDATE payments SET recorded_at=paid_at,
    reference=CONCAT(IF(method='CASH','PT','GD'),DATE_FORMAT(paid_at,'%y%m%d'),'-',LPAD(id,5,'0'));
UPDATE contributions c JOIN apartments a ON a.id=c.apartment_id SET c.reference=CONCAT('QCD-2611-',a.code);
INSERT INTO payments(charge_id,paid_at,recorded_at,payer_name,amount,applied_amount,method,reference,note,recorded_by)
WITH plan AS (
    SELECT c.id,d.code,d.display_name,f.name,p.period_month m,
           TIMESTAMP(DATE_ADD(p.issue_date,INTERVAL (2+MOD(c.apartment_id*3+p.period_month,10)) DAY),
                     MAKETIME(8+MOD(c.apartment_id,9),MOD(f.id*7+c.apartment_id,60),0)) stamp,
           IF(f.code='SERVICE' AND p.period_month=12 AND d.code IN ('A101','A508','B703'),FLOOR(c.amount/20000)*10000,c.amount) paid,
           IF(f.code='UTILITY_WATER' AND MOD(c.apartment_id,3)=0,'CASH','BANK_TRANSFER') method
    FROM charges c JOIN billing_periods p ON p.id=c.billing_period_id JOIN fee_types f ON f.id=c.fee_type_id
    JOIN demo_actor d ON d.apartment_id=c.apartment_id AND d.member_no=CASE
        WHEN f.code='MANAGEMENT' THEN 2
        WHEN f.code='UTILITY_INTERNET' THEN d.adults ELSE 1 END
    LEFT JOIN payments pm ON pm.charge_id=c.id
    WHERE c.amount>0 AND pm.id IS NULL
      AND NOT (p.period_month=11 AND f.code='SERVICE' AND d.code IN ('A508','A613'))
      AND NOT (p.period_month=12 AND f.code='SERVICE' AND d.code NOT IN ('A101','A508','B703'))
      AND NOT (p.period_month=12 AND f.code='UTILITY_ELECTRICITY')
)
SELECT id,stamp,stamp,display_name,paid,paid,method,CONCAT(IF(method='CASH','PT','GD'),DATE_FORMAT(stamp,'%y%m%d'),'-',code,'-',id),
       CONCAT(name,' tháng ',LPAD(m,2,'0'),'/2026'),@cashier FROM plan ORDER BY stamp,id;

-- A305 nộp trước 100.000 đồng tại quầy, sau đó nhận lại một nửa. Phần đã trừ nợ không đổi.
SET @advance=(SELECT pm.id FROM payments pm JOIN charges c ON c.id=pm.charge_id
    JOIN billing_periods p ON p.id=c.billing_period_id JOIN fee_types f ON f.id=c.fee_type_id
    WHERE c.apartment_code_snapshot='A305' AND p.period_month=12 AND f.code='UTILITY_WATER');
UPDATE payments SET amount=applied_amount+100000, note='Tiền nước tháng 12/2026 và nộp trước 100.000 đồng' WHERE id=@advance;
INSERT INTO payment_corrections(payment_id,kind,cash_delta,allocation_delta,effective_date,reason,recorded_by,recorded_at,idempotency_key)
VALUES (@advance,'REFUND',-50000,0,'2026-12-14','Hoàn một phần tiền nộp trước tại quầy theo đề nghị của hộ A305',
        @cashier,'2026-12-14 10:15:00','HT-261214-A305');
INSERT INTO apartment_credits(apartment_id,source_payment_id,amount,remaining_amount,created_at)
SELECT c.apartment_id,pm.id,50000,50000,pm.paid_at FROM payments pm JOIN charges c ON c.id=pm.charge_id WHERE pm.id=@advance;

UPDATE billing_periods SET closed=TRUE WHERE period_month IN (9,10);
INSERT INTO billing_period_events(billing_period_id,closed,changed_by,changed_at,reason)
SELECT id,TRUE,@cashier,TIMESTAMP(LAST_DAY(issue_date),'17:00:00'),'Đã đối chiếu phiếu thu, sao kê và sổ chi cuối tháng'
FROM billing_periods WHERE closed;

INSERT INTO transfer_submissions(charge_id,submitted_by,payer_name,transferred_on,amount,reference,status,submitted_at,reviewed_at,reviewed_by,payment_id)
SELECT pm.charge_id,d.user_id,pm.payer_name,DATE(pm.paid_at),pm.amount,pm.reference,'CONFIRMED',
       DATE_SUB(pm.paid_at,INTERVAL 12 MINUTE),pm.paid_at,@cashier,pm.id
FROM payments pm JOIN charges c ON c.id=pm.charge_id JOIN demo_actor d ON d.apartment_id=c.apartment_id AND d.display_name=pm.payer_name
WHERE pm.method='BANK_TRANSFER';
INSERT INTO transfer_submissions(charge_id,submitted_by,payer_name,transferred_on,amount,reference,status,submitted_at)
SELECT c.id,d.user_id,d.display_name,'2026-12-23',c.amount,CONCAT('FT26357-',d.code,'-8462'),'PENDING','2026-12-23 18:42:00'
FROM charges c JOIN demo_actor d ON d.apartment_id=c.apartment_id AND d.member_no=1
JOIN billing_periods p ON p.id=c.billing_period_id JOIN fee_types f ON f.id=c.fee_type_id
WHERE p.period_month=12 AND f.code='UTILITY_ELECTRICITY' AND d.code IN ('A101','A613','C512');
INSERT INTO transfer_submissions(charge_id,submitted_by,payer_name,transferred_on,amount,reference,status,submitted_at,reviewed_at,reviewed_by,review_note)
SELECT c.id,d.user_id,d.display_name,'2026-12-16',c.amount,'FT26350-31862','REJECTED','2026-12-16 14:00:00','2026-12-16 16:25:00',
       @cashier,'Mã giao dịch thuộc khoản thanh toán khác. Vui lòng đối chiếu lại biên nhận ngân hàng.'
FROM charges c JOIN demo_actor d ON d.apartment_id=c.apartment_id JOIN billing_periods p ON p.id=c.billing_period_id
JOIN fee_types f ON f.id=c.fee_type_id WHERE d.username='nguyen.minh.an' AND p.period_month=12 AND f.code='UTILITY_ELECTRICITY';

INSERT INTO contribution_campaigns(fee_type_id,start_date,end_date,created_by,created_at)
SELECT id,'2026-09-01','2026-12-31',@admin_id,'2026-08-28 09:00:00' FROM fee_types WHERE code='COMMUNITY_FUND';
INSERT INTO contributions(fee_type_id,apartment_id,received_on,amount,method,reference,note,recorded_by)
SELECT f.id,d.apartment_id,DATE_ADD('2026-12-01',INTERVAL MOD(d.seq,15) DAY),
       ELT(1+MOD(d.seq,4),50000,100000,150000,200000),IF(MOD(d.seq,3)=0,'CASH','BANK_TRANSFER'),
       CONCAT('QCD-2612-',d.code),'Góp mua sách và đồ dùng cho phòng sinh hoạt chung',@cashier
FROM demo_actor d JOIN fee_types f ON f.code='COMMUNITY_FUND' WHERE d.member_no=1;
INSERT INTO bank_transactions(reference,booked_on,amount,payer_name,description,imported_by,imported_at,payment_id,contribution_id,matched_by,matched_at)
SELECT reference,DATE(paid_at),amount,payer_name,CONCAT('BM',charge_id),@cashier,paid_at,id,NULL,@cashier,paid_at
FROM payments WHERE method='BANK_TRANSFER'
UNION ALL
SELECT c.reference,c.received_on,c.amount,a.household_name,'Quỹ vì cộng đồng',@cashier,c.received_on,NULL,c.id,@cashier,c.received_on
FROM contributions c JOIN apartments a ON a.id=c.apartment_id WHERE c.method='BANK_TRANSFER';
INSERT INTO bank_transactions(reference,booked_on,amount,payer_name,description,imported_by,imported_at)
SELECT reference,transferred_on,amount,payer_name,CONCAT('BM',charge_id),@cashier,'2026-12-23 19:00:00'
FROM transfer_submissions WHERE status='PENDING';

-- Chi phí thực tế theo hợp đồng và tháng hạch toán.
INSERT INTO contractors(name,service,phone,created_by) VALUES
 ('An ninh Đông Phong','An ninh','02437614285',@admin_id),('Dịch vụ đô thị Mộc Lan','Vệ sinh','02438627153',@admin_id),
 ('Kỹ thuật thang máy Nhật Huy','Bảo trì','02436421587',@admin_id),('Cây xanh Nam Hà','Cảnh quan','02435264871',@admin_id);
INSERT INTO expenses(expense_date,category,description,amount,recorded_by,created_at)
SELECT DATE_ADD(p.issue_date,INTERVAL x.day_offset DAY),x.category,CONCAT(x.detail,' tháng ',p.period_month,'/2026'),
       x.base_amount+x.change_amount*(p.period_month-9),@cashier,DATE_ADD(p.issue_date,INTERVAL x.day_offset DAY)
FROM billing_periods p CROSS JOIN (
    SELECT 4 day_offset,'An ninh' category,'Trực sảnh và kiểm soát lối vào' detail,5800000 base_amount,0 change_amount
    UNION ALL SELECT 7,'Vệ sinh','Vệ sinh hành lang và khu vực chung',2400000,0
    UNION ALL SELECT 11,'Bảo trì','Bảo dưỡng thang máy định kỳ',1750000,0
    UNION ALL SELECT 15,'Điện chung','Chiếu sáng, máy bơm và thang máy',3280000,-65000
    UNION ALL SELECT 19,'Cảnh quan','Chăm sóc cây xanh nội khu',480000,0
    UNION ALL SELECT 21,'Vật tư','Thay bóng đèn và bổ sung dụng cụ vệ sinh',310000,25000
) x;
INSERT INTO contractor_expenses(expense_id,contractor_id,linked_by,linked_at)
SELECT e.id,c.id,@cashier,e.created_at FROM expenses e JOIN contractors c ON c.service=e.category;
INSERT INTO expense_history(expense_id,before_date,before_category,before_description,before_amount,after_date,after_category,after_description,after_amount,edited_by,edited_at)
SELECT id,expense_date,category,'Vật tư sảnh và hành lang',amount,expense_date,category,description,amount,@cashier,DATE_ADD(created_at,INTERVAL 2 HOUR)
FROM expenses WHERE category='Vật tư';
UPDATE expenses SET revision=1 WHERE category='Vật tư';
INSERT INTO access_cards(apartment_id,code,status,changed_by,updated_at)
SELECT apartment_id,CONCAT('BM-',code,'-',LPAD(member_no,2,'0')),'ACTIVE',@admin_id,
       TIMESTAMP(DATE_ADD(DATE(created_at),INTERVAL 1 DAY),MAKETIME(9,MOD(seq*7,60),0)) FROM demo_actor;
INSERT INTO access_cards(apartment_id,code,status,changed_by,updated_at)
SELECT id,CONCAT('BM-',code,'-00'),IF(code='A305','LOCKED','RETURNED'),@admin_id,'2026-12-18 16:10:00'
FROM apartments WHERE code IN ('A305','B809');

-- Đơn bảo trì và khách lưu trú gắn với người đăng ký, kể cả thành viên phụ.
CREATE TEMPORARY TABLE demo_visit(login VARCHAR(64) PRIMARY KEY,guest VARCHAR(100),subject VARCHAR(120),detail VARCHAR(500),repair VARCHAR(500));
INSERT INTO demo_visit VALUES
 ('nguyen.minh.an','Nguyễn Đức Tuấn','Đèn hành lang chập chờn','Đèn cạnh biển số căn A101 nhấp nháy vào buổi tối.','Thay bộ nguồn đèn LED hành lang.'),
 ('a101.2','Phạm Hà Thu','Cửa kính sảnh đóng quá nhanh','Cửa kính phía sân thường đóng sầm khi có gió.','Chỉnh van giảm tốc tay co cửa.'),
 ('a110','Tạ Minh Trí','Quạt thông gió rung','Quạt cuối hành lang phát tiếng rung khi khởi động.','Thay đệm cao su chân quạt.'),
 ('a110.2','Huỳnh Bảo Trâm','Nút gọi thang bị kẹt','Nút gọi thang lên tại tầng một bị lún.','Thay lò xo cụm nút gọi tầng.'),
 ('a110.3','Trịnh Huyền My','Ổ khóa phòng thư khó mở','Chìa khóa hộp thư thường mắc khi rút ra.','Căn lại lẫy khóa hộp thư.'),
 ('a204','Trần Ngọc Duy','Thoát nước ban công chậm','Sau mưa, nước còn đọng cạnh ống thoát chung.','Thông rửa đoạn ống gom nước mưa.'),
 ('a204.2','Lê Hồng Nhung','Tay vịn cầu thang lỏng','Tay vịn đoạn chiếu nghỉ tầng hai bị lung lay.','Gia cố hai vít nở tại chiếu nghỉ.'),
 ('a204.3','Trần Quốc Thịnh','Giá để xe đạp lệch','Thanh giữ bánh xe tại ô số 8 bị nghiêng.','Hàn lại chân đỡ và sơn chống gỉ.'),
 ('a305','Lê Hồng Hải','Thấm nước ở hộp kỹ thuật','Tường ngoài hộp kỹ thuật tầng ba có vệt ẩm.','Thay gioăng nối ống cấp nước.'),
 ('a305.2','Lê Quang Tiến','Đèn cầu thang không sáng','Bóng đèn chiếu nghỉ tầng ba đã tắt.','Thay bóng đèn và kiểm tra cảm biến.'),
 ('a407','Phạm Hữu Toàn','Chuông cửa mất tiếng','Màn hình liên lạc sảnh có hình nhưng mất âm thanh.','Bấm lại đầu nối dây tín hiệu.'),
 ('a407.2','Đặng Ngọc Thảo','Cửa thoát hiểm khó khép','Cánh cửa cọ nền tại góc dưới bên phải.','Căn bản lề và kiểm tra độ kín.'),
 ('a508','Đỗ Bích Thủy','Thang máy dừng lệch sàn','Sàn cabin có độ chênh khi dừng ở tầng năm.','Đơn vị bảo trì đã hiệu chỉnh cảm biến bằng tầng.'),
 ('a508.2','Đỗ Tiến Thành','Rò van đồng hồ nước','Có giọt nước dưới van sau đồng hồ.','Thay van và thử kín đường ống.'),
 ('a612','Vũ Quốc Trung','Đèn báo tầng không sáng','Bảng hiển thị bên ngoài thang số hai bị tối.','Thay mô đun hiển thị tầng.'),
 ('a612.2','Nguyễn Thu Vân','Khe cửa sổ hành lang hở','Gió lùa qua khe cửa gần thang máy.','Lắp lại gioăng cao su khung cửa.'),
 ('a612.3','Vũ Thị Hòa','Ghế nghỉ sân trong bị lỏng','Mặt ghế gỗ gần bồn hoa có thanh bị xê dịch.','Siết vít và thay thanh gỗ hỏng.'),
 ('a613','Huỳnh Thái Sơn','Đường ống cấp nước có tiếng gõ','Ống trong hộp kỹ thuật kêu khi khóa vòi.','Bổ sung đai treo giảm chấn.'),
 ('a613.2','Cao Khánh Vy','Đèn cảm ứng sáng liên tục','Đèn trước phòng rác không tự tắt.','Thay cảm biến chuyển động.'),
 ('b703','Nguyễn Hoài Nam','Mùi từ phễu thu sàn','Có mùi ở phễu thoát khu giặt sau khi mưa.','Thay lõi ngăn mùi và vệ sinh phễu.'),
 ('b703.2','Đinh Thanh Hải','Camera sảnh bị lệch góc','Camera cửa phụ quay vào tường sau đợt sơn sửa.','Cố định lại chân đế và chỉnh góc quan sát.'),
 ('b809','Bùi Hữu Phúc','Áp lực nước yếu','Lưu lượng nước giảm vào giờ cao điểm buổi sáng.','Vệ sinh lưới lọc đầu nguồn tầng tám.'),
 ('b809.2','Bùi Việt Hoàng','Ổ cắm phòng sinh hoạt mất điện','Ổ cắm cạnh bàn đọc sách không có điện.','Thay ổ cắm và kiểm tra chống rò.'),
 ('b809.3','Đào Ngọc Quyên','Bản lề cửa phòng rác kêu','Cửa phòng rác phát tiếng rít khi mở.','Bôi trơn và căn lại bản lề.'),
 ('c512','Lê Thanh Bình','Ống thoát điều hòa chảy ra ban công','Nước nhỏ ở mối nối ống thoát chung.','Dán lại mối nối và thử thoát nước.'),
 ('c512.2','Lê Tùng Lâm','Tấm trần hành lang bị xệ','Tấm trần trước cửa thang bộ lệch khỏi khung.','Cố định khung và lắp lại tấm trần.'),
 ('c1002','Hoàng Ngọc Ánh','Nứt ron gạch sảnh tầng mười','Đường ron gạch cạnh thang máy bị bong.','Chà lại ron và vệ sinh bề mặt.'),
 ('c1002.2','Ngô Thành Công','Chuông gọi bảo vệ bị rè','Âm thanh tại máy liên lạc bị nhiễu.','Thay dây tín hiệu và thử cuộc gọi.');
UPDATE resident_requests q JOIN demo_actor d ON d.apartment_id=q.apartment_id AND d.member_no=1
SET q.created_by=d.user_id,q.created_at=IF(d.code='B809','2026-11-08 10:20:00','2026-12-18 09:05:00'),
    q.updated_at=CASE d.code WHEN 'B809' THEN '2026-11-09 10:20:00' WHEN 'A305' THEN '2026-12-18 16:10:00' ELSE '2026-12-18 09:05:00' END;
INSERT INTO resident_requests(apartment_id,reporter_name,category,subject,description,status,handling_note,created_by,created_at,updated_at,revision)
SELECT d.apartment_id,d.display_name,'MAINTENANCE',v.subject,v.detail,'RESOLVED',v.repair,d.user_id,
       DATE_ADD('2026-09-01 09:30:00',INTERVAL (d.seq*3) DAY),DATE_ADD('2026-09-03 14:00:00',INTERVAL (d.seq*3) DAY),3
FROM demo_actor d JOIN demo_visit v ON v.login=d.username;
INSERT INTO resident_request_events(request_id,from_status,to_status,actor_id,reason,created_at)
SELECT id,NULL,'RECEIVED',created_by,subject,created_at FROM resident_requests
UNION ALL SELECT id,'RECEIVED','IN_PROGRESS',@admin_id,'Đã tiếp nhận và phân công xử lý',DATE_ADD(created_at,INTERVAL 1 HOUR)
FROM resident_requests WHERE status<>'RECEIVED'
UNION ALL SELECT id,'IN_PROGRESS','RESOLVED',@admin_id,handling_note,updated_at FROM resident_requests WHERE status='RESOLVED';
INSERT INTO maintenance_ratings(request_id,rated_by,stars,feedback,rated_at)
SELECT q.id,q.created_by,IF(MOD(d.seq,3)=0,4,5),
       ELT(1+MOD(d.seq,3),'Đã khắc phục, mong lần sau báo giờ đến sớm hơn.','Kỹ thuật đến đúng hẹn, xử lý gọn gàng.','Đã kiểm tra lại, hiện hoạt động bình thường.'),
       DATE_ADD(q.updated_at,INTERVAL 6 HOUR)
FROM resident_requests q JOIN demo_actor d ON d.user_id=q.created_by
WHERE q.category='MAINTENANCE' AND q.status='RESOLVED' AND d.username NOT IN ('a110.2','a613','b703.2');
INSERT INTO overnight_guests(apartment_id,registered_by,guest_name,arrival,departure,status,registered_at,reviewed_by,reviewed_at)
SELECT d.apartment_id,d.user_id,v.guest,DATE_ADD('2026-10-01',INTERVAL (d.seq*2) DAY),
       DATE_ADD('2026-10-01',INTERVAL (d.seq*2+1+MOD(d.seq,3)) DAY),'APPROVED',
       DATE_ADD('2026-09-29 17:00:00',INTERVAL (d.seq*2) DAY),@admin_id,DATE_ADD('2026-09-30 08:30:00',INTERVAL (d.seq*2) DAY)
FROM demo_actor d JOIN demo_visit v ON v.login=d.username;
INSERT INTO overnight_guests(apartment_id,registered_by,guest_name,arrival,departure,registered_at)
SELECT apartment_id,user_id,'Nguyễn Thanh Tùng','2026-12-27','2026-12-29','2026-12-23 18:05:00'
FROM demo_actor WHERE username='nguyen.minh.an';

INSERT INTO community_polls(question,created_by,created_at,closed_by,closed_at) VALUES
 ('Nên bố trí góc đọc sách ở đâu?',@admin_id,'2026-10-01 09:00:00',@admin_id,'2026-10-15 18:00:00'),
 ('Gia đình bạn thuận tiện tham gia buổi tập huấn phòng cháy vào lúc nào?',@admin_id,'2026-12-20 08:30:00',NULL,NULL);
SET @poll=LAST_INSERT_ID();
INSERT INTO community_poll_options(poll_id,label) VALUES (@poll,'Phòng sinh hoạt chung'),(@poll,'Sảnh tòa A'),(@poll,'Tầng trệt tòa C');
SET @option=LAST_INSERT_ID();
INSERT INTO community_votes(poll_id,apartment_id,option_id,voted_at)
SELECT @poll,apartment_id,@option+IF(MOD(seq,4)<2,0,1+MOD(seq,2)),DATE_ADD('2026-10-02 19:00:00',INTERVAL MOD(seq,11) DAY)
FROM demo_actor WHERE member_no=1;
INSERT INTO community_poll_options(poll_id,label) VALUES (@poll+1,'Sáng thứ Bảy'),(@poll+1,'Chiều thứ Bảy'),(@poll+1,'Sáng Chủ nhật');
SET @option=LAST_INSERT_ID();
INSERT INTO community_votes(poll_id,apartment_id,option_id,voted_at)
SELECT @poll+1,apartment_id,@option+MOD(seq,3),DATE_ADD('2026-12-21 09:30:00',INTERVAL seq HOUR)
FROM demo_actor WHERE member_no=1 AND code IN ('A110','A204','A613','B809','C512');

-- Ảnh chụp công nợ lúc phát hành, trước khi phát sinh thanh toán.
SET SESSION group_concat_max_len=8192;
INSERT INTO resident_notices(billing_period_id,apartment_id,apartment_code,kind,delivery_key,period_snapshot,due_date_snapshot,body_snapshot,amount,sent_by,sent_at)
SELECT p.id,a.id,a.code,'FEE_NOTICE','ISSUED',DATE_FORMAT(p.issue_date,'%m/%Y'),p.due_date,
       CONCAT('Thông báo kỳ ',DATE_FORMAT(p.issue_date,'%m/%Y'),' · Căn ',a.code,'\n',
              GROUP_CONCAT(CONCAT('BM',c.id,' · ',f.name,' · ',FORMAT(c.amount,0,'vi_VN'),' đ') ORDER BY f.name SEPARATOR '\n'),
              '\nTổng phải nộp khi phát hành ',FORMAT(SUM(c.amount),0,'vi_VN'),' đ. Hạn nộp ',DATE_FORMAT(p.due_date,'%d/%m/%Y'),'.'),
       SUM(c.amount),@cashier,TIMESTAMP(p.issue_date,'09:00:00')
FROM charges c JOIN apartments a ON a.id=c.apartment_id JOIN billing_periods p ON p.id=c.billing_period_id JOIN fee_types f ON f.id=c.fee_type_id
WHERE c.amount>0 GROUP BY p.id,a.id;
-- Chỉ có kết quả lịch sử ở miền dành cho ví dụ. Không xếp thư vào hàng đợi SMTP.
INSERT INTO resident_notice_emails(notice_id,recipient_id,address,queued_by,status,queued_at,finished_at)
SELECT n.id,d.user_id,d.email,@cashier,'ACCEPTED',n.sent_at,DATE_ADD(n.sent_at,INTERVAL d.seq SECOND)
FROM resident_notices n JOIN demo_actor d ON d.apartment_id=n.apartment_id AND d.email LIKE '%@example.test'
WHERE n.period_snapshot='11/2026';
INSERT INTO resident_notices(billing_period_id,apartment_id,apartment_code,kind,delivery_key,period_snapshot,due_date_snapshot,body_snapshot,amount,sent_by,sent_at)
SELECT p.id,a.id,a.code,'DEBT_REMINDER',DATE_ADD(p.due_date,INTERVAL 5 DAY),DATE_FORMAT(p.issue_date,'%m/%Y'),p.due_date,
       CONCAT('Căn ',a.code,' còn ',FORMAT(SUM(c.amount-COALESCE(pm.applied_amount,0)),0,'vi_VN'),
              ' đ của kỳ ',DATE_FORMAT(p.issue_date,'%m/%Y'),'. Vui lòng kiểm tra bảng kê.'),
       SUM(c.amount-COALESCE(pm.applied_amount,0)),NULL,TIMESTAMP(DATE_ADD(p.due_date,INTERVAL 5 DAY),'09:00:00')
FROM charges c JOIN apartments a ON a.id=c.apartment_id JOIN billing_periods p ON p.id=c.billing_period_id
LEFT JOIN payments pm ON pm.charge_id=c.id WHERE p.period_month IN (11,12)
GROUP BY p.id,a.id HAVING SUM(c.amount-COALESCE(pm.applied_amount,0))>0;
INSERT INTO reminder_schedule(id,enabled,interval_days,last_run) VALUES (1,FALSE,7,'2026-12-20');
INSERT INTO emergency_notices(message,sent_by,sender_name,sent_at)
SELECT 'Đã khắc phục sự cố cấp nước lúc 16 giờ. Vui lòng xả nước trong ít phút trước khi sử dụng.',id,display_name,'2026-11-17 16:10:00'
FROM app_users WHERE id=@admin_id;
SET @alert=LAST_INSERT_ID();
INSERT INTO emergency_notice_recipients(notice_id,recipient_id,acknowledged_at)
SELECT @alert,user_id,DATE_ADD('2026-11-17 16:12:00',INTERVAL seq MINUTE) FROM demo_actor;

-- Chính sách thủ công. Một lần miễn lãi, không tự tạo thêm khoản thu.
INSERT INTO late_fee_policies(fee_type_id,enabled,auto_on_issue,grace_days,annual_percent,effective_from,approval_reference,changed_by,changed_at)
SELECT id,TRUE,FALSE,5,6,'2026-11-01','Nghị quyết hội nghị cư dân số 08/2026 ngày 25/10/2026',@admin_id,'2026-10-26 09:00:00'
FROM fee_types WHERE code='SERVICE';
SET @policy=LAST_INSERT_ID();
INSERT INTO late_fee_decisions(source_charge_id,policy_id,due_date,as_of_date,principal,interest_days,interest_amount,waiver_reason,decided_by,decided_at)
SELECT c.id,@policy,p.due_date,'2026-11-30',c.amount-pm.applied_amount,10,ROUND((c.amount-pm.applied_amount)*6*10/36500),
       'Miễn lãi theo biên bản gia hạn nộp phí của hộ A407.',@admin_id,'2026-11-30 16:30:00'
FROM charges c JOIN payments pm ON pm.charge_id=c.id JOIN billing_periods p ON p.id=c.billing_period_id JOIN fee_types f ON f.id=c.fee_type_id
WHERE p.period_month=11 AND c.apartment_code_snapshot='A407' AND f.code='SERVICE';

-- Dừng khởi tạo nếu một tài khoản không có lịch sử cá nhân hoặc một hộ thiếu kỳ thu.
INSERT INTO demo_scope SELECT COUNT(*)=28 FROM demo_actor;
INSERT INTO demo_scope SELECT NOT EXISTS (
    SELECT 1 FROM demo_actor d
    WHERE NOT EXISTS (SELECT 1 FROM transfer_submissions s WHERE s.submitted_by=d.user_id AND s.status='CONFIRMED')
       OR NOT EXISTS (SELECT 1 FROM overnight_guests g WHERE g.registered_by=d.user_id)
       OR NOT EXISTS (SELECT 1 FROM resident_requests q WHERE q.created_by=d.user_id AND q.category='MAINTENANCE' AND q.status='RESOLVED')
);
INSERT INTO demo_scope SELECT NOT EXISTS (
    SELECT 1 FROM apartments a CROSS JOIN billing_periods p WHERE a.active
    AND (SELECT COUNT(*) FROM charges c WHERE c.apartment_id=a.id AND c.billing_period_id=p.id)<>7
);
COMMIT;
