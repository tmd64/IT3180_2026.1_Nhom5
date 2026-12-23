-- Chỉ cấp tài khoản cho danh sách hư cấu cố định. Không cấp quyền cho người thêm sau buổi demo.
-- Tên đăng nhập là mã căn của chủ hộ, thêm .2, .3, ... cho các thành viên. Giữ nguyên chủ hộ A101.
SET NAMES utf8mb4;
CREATE TEMPORARY TABLE demo_target (ok TINYINT NOT NULL CHECK (ok = 1));
INSERT INTO demo_target SELECT @@hostname = 'bluemoon-demo-mysql' AND DATABASE() = 'bluemoon'
    AND (SELECT COUNT(*) FROM apartments) = 13 AND (SELECT COUNT(*) FROM app_users) = 3;

CREATE TEMPORARY TABLE demo_logins (
    login VARCHAR(64) PRIMARY KEY, full_name VARCHAR(50), born DATE
);
INSERT INTO demo_logins VALUES
    ('a101.2', 'Phạm Ngọc Mai', '1987-09-24'),
    ('a110', 'Tạ Hải Nhung', '1997-01-03'),
    ('a110.2', 'Huỳnh Minh Nhi', '2000-02-26'),
    ('a110.3', 'Trịnh Thu Phương', '1999-08-17'),
    ('a204', 'Trần Gia Bảo', '1979-01-30'),
    ('a204.2', 'Lê Thanh Hương', '1982-11-07'),
    ('a204.3', 'Trần Minh Đức', '2007-05-19'),
    ('a305', 'Lê Thu Hà', '1990-04-22'),
    ('a305.2', 'Lê Minh Quân', '1960-12-03'),
    ('a407', 'Phạm Quốc Huy', '1988-07-11'),
    ('a407.2', 'Đặng Ngọc Linh', '1991-02-16'),
    ('a508', 'Đỗ Mai Anh', '1986-05-09'),
    ('a508.2', 'Đỗ Quang Lâm', '1984-12-02'),
    ('a612', 'Vũ Hoàng Nam', '1983-10-14'),
    ('a612.2', 'Nguyễn Hải Yến', '1985-08-05'),
    ('a612.3', 'Vũ Văn Tâm', '1958-06-02'),
    ('a613', 'Huỳnh Thái Dũng', '1978-02-24'),
    ('a613.2', 'Cao Mỹ Hương', '1979-05-17'),
    ('b703', 'Nguyễn Lan Chi', '1994-06-27'),
    ('b703.2', 'Đinh Nhật Minh', '1991-06-08'),
    ('b809', 'Bùi Đức Long', '1976-09-19'),
    ('b809.2', 'Bùi Đức Anh', '2004-01-08'),
    ('b809.3', 'Đào Thu Hạnh', '1979-01-24'),
    ('c1002', 'Hoàng Ngọc Linh', '1992-12-15'),
    ('c1002.2', 'Ngô Thành Đạt', '1990-08-03'),
    ('c512', 'Lê Mỹ Dung', '1992-04-22'),
    ('c512.2', 'Lê Xuân Toàn', '1993-05-19');
SET @demo_hash = '$2a$10$Vgtp/jmFwlRZsuxvkwO1PepcgQB8LsSa3Ss98bGa47OVEnjoEBpny';
START TRANSACTION;
-- Mỗi người trưởng thành dùng tài khoản riêng. Trẻ em chỉ có hồ sơ nhân khẩu.
INSERT INTO app_users(username,password_hash,display_name,role,email,phone,apartment_id,created_at)
SELECT d.login,@demo_hash,r.full_name,'RESIDENT',CONCAT(d.login,'@example.test'),
       IF(r.relationship='HEAD',a.contact_phone,
          CONCAT(ELT(1+MOD(r.id,6),'096','083','037','091','085','098'),LPAD(MOD(r.id*35791+4210653,10000000),7,'0'))),
       a.id,GREATEST(r.move_in_date,DATE_ADD(r.date_of_birth, INTERVAL 18 YEAR))
FROM demo_logins d JOIN apartments a ON a.code=UPPER(SUBSTRING_INDEX(d.login,'.',1)) AND a.active
JOIN residents r ON r.apartment_id=a.id AND r.full_name=d.full_name AND r.date_of_birth=d.born
WHERE r.move_out_date IS NULL AND d.born <= '2008-09-01' ORDER BY d.login;
-- Giữ nguyên email và điện thoại đăng nhập có trong demo-data.sql.
UPDATE apartments a JOIN app_users u ON a.id=u.apartment_id
SET a.contact_phone=u.phone,a.updated_at=a.move_in_date,u.created_at=a.move_in_date WHERE u.username='nguyen.minh.an';
UPDATE app_users SET created_at='2020-01-01' WHERE role IN ('ADMIN','ACCOUNTANT');
INSERT INTO account_login_state(user_id) SELECT u.id FROM app_users u JOIN demo_logins d ON d.login=u.username;
INSERT INTO household_accounts(user_id,resident_id,created_by,linked_at)
SELECT u.id,r.id,admin.id,u.created_at FROM app_users u JOIN residents r ON r.apartment_id=u.apartment_id AND r.full_name=u.display_name
JOIN app_users admin ON admin.username='admin' WHERE u.role='RESIDENT';
INSERT INTO account_recovery(user_id,resident_id,verified_national_id,verified_phone)
SELECT u.id,r.id,r.national_id,u.phone FROM app_users u JOIN household_accounts h ON h.user_id=u.id
JOIN residents r ON r.id=h.current_resident_id;
COMMIT;
