# Từ điển dữ liệu BlueMoon

Tài liệu giải thích mục đích của 45 bảng trong database sau khi khởi tạo đầy đủ schema và các module household, community, facilities, latefees. Tên cột, kiểu dữ liệu, giá trị enum, khóa và ràng buộc chính xác nằm trong các tệp SQL tại `src/main/resources/db`; lệch nhau thì theo schema. Các cột `TIMESTAMP` dùng múi giờ database; nghiệp vụ ngày tiền, ngày chốt và báo cáo tính theo giờ Việt Nam.

## Tài khoản, căn hộ và cư dân

| Bảng | Lưu gì | Liên hệ chính |
|---|---|---|
| `app_users` | Tài khoản, thông tin đăng nhập đã băm, vai trò, trạng thái và phiên bản phiên. | Tài khoản cư dân có thể gắn với một căn hộ; các bảng nghiệp vụ tham chiếu tới người ghi nhận. |
| `account_login_state` | Số lần đăng nhập sai và thời điểm hết khóa tạm. | Một dòng cho mỗi tài khoản; xóa cùng tài khoản. |
| `password_reset_events` | Lịch sử cấp lại mật khẩu bởi quản trị viên và thời điểm thực hiện. | Không lưu mật khẩu hay mã xác minh. |
| `account_recovery` | Yêu cầu khôi phục mật khẩu đã xác minh danh tính, thử thách và bộ đếm nhập sai. | Lưu giá trị băm của mã xác minh, không lưu mã gốc. Một yêu cầu cho mỗi tài khoản cư dân. |
| `apartments` | Mã căn, mã hộ khẩu, diện tích, địa chỉ, người liên hệ, số điện thoại liên hệ, ngày nhận nhà và tình trạng căn. | `household_name` là người liên hệ của căn, độc lập với chủ hộ trong bảng `residents`. Hồ sơ gốc cho cư dân, phương tiện, hóa đơn và các khoản theo căn. |
| `residents` | Hồ sơ theo từng lần cư trú tại một căn hộ, với giấy tờ, quan hệ, ngày đến và ngày đi. | Giữ hồ sơ đã chuyển đi. Mỗi số giấy tờ chỉ có một hồ sơ hiện hành và mỗi căn hộ tối đa một chủ hộ hiện hành. Ngày sinh dùng kiểm tra ngày bắt đầu biến động cư trú. |
| `household_accounts` | Liên kết tài khoản cư dân với hồ sơ nhân khẩu trong hộ, có thời điểm thu hồi. | Chỉ một liên kết hiện hành cho mỗi nhân khẩu; liên kết cũ giữ nguyên để đối chiếu. |
| `household_handovers` | Biên bản bàn giao chủ hộ mới, người nhận tài khoản và các mốc `last_payment`, `last_contribution`, `last_notice`. | Phiếu thu, khoản đóng góp và thông báo có mã không lớn hơn mốc tương ứng thuộc hộ cũ và không hiện cho chủ hộ mới. Công nợ, số dư nộp trước và hợp đồng dịch vụ gắn với căn hộ vẫn giữ nguyên. |
| `residence_changes` | Lịch sử thường trú, tạm trú hoặc tạm vắng, khoảng ngày, lý do và người ghi nhận. | Ngày bắt đầu không trước ngày sinh; cùng một trạng thái không được trùng hoặc chồng lấn thời gian. Trạng thái khác nhau có thể cùng ngày. Bảng không dùng để tính nhân khẩu tại thời điểm phát hành. |
| `vehicles` | Loại xe, biển số, trạng thái, ngày bắt đầu `registered_from` và ngày ngừng `stopped_on`. | Mỗi biển số chỉ có một đăng ký đang hoạt động. Hồ sơ cũ dùng ngày tạo `registered_at` theo giờ Việt Nam nếu thiếu ngày bắt đầu. Xe cũ đã ngừng nhưng thiếu ngày ngừng được loại khỏi phép tính. |

## Khoản thu, kỳ thu và hóa đơn

| Bảng | Lưu gì | Liên hệ chính |
|---|---|---|
| `fee_types` | Danh mục khoản thu gồm mã duy nhất, tên, bắt buộc hay tự nguyện, cách tính và trạng thái. | Báo cáo tháng và nhiều màn hình gom theo `id`, hiển thị mã cùng tên nên hai loại phí trùng tên vẫn là hai dòng riêng. |
| `fee_rates` | Đơn giá và ngày bắt đầu áp dụng cho khoản thu. | Một khoản thu không có hai đơn giá cùng ngày hiệu lực. |
| `contribution_campaigns` | Ngày bắt đầu, ngày kết thúc và người tạo đợt đóng góp tự nguyện. | Một đợt gắn với một loại thu tự nguyện; các loại thu tự nguyện cũ không cần bản ghi tại đây. |
| `utility_bills` | Hóa đơn điện, nước hoặc internet theo căn và tháng, có nhà cung cấp, mã đối chiếu và người nhập. | Mỗi căn có tối đa một hóa đơn cho cùng tháng và loại tiện ích. Khi đã phát hành vào kỳ thu thì không sửa hoặc xóa. |
| `billing_periods` | Tháng thu, ngày phát hành, hạn nộp, người tạo và trạng thái chốt sổ. | Mỗi tháng/năm chỉ có một kỳ; một kỳ có nhiều bảng kê. Kỳ đã chốt chặn thu mới, nhắc nợ tự động và phát hành bổ sung. |
| `billing_period_events` | Lịch sử đóng hoặc mở lại kỳ thu, người thực hiện, thời điểm và lý do. | Mỗi lần đổi trạng thái chốt sổ có một dòng. Mở lại bắt buộc ghi lý do. |
| `charges` | Khoản phải thu của căn hộ trong kỳ, gồm cách tính, số lượng, đơn giá, số tiền và các trường chụp tại thời điểm phát hành. | `apartment_code_snapshot`, `household_name_snapshot`, `calculation_basis_snapshot`, `quantity_snapshot`, `unit_price_snapshot`, `service_move_in_date_snapshot`, `vehicle_days_snapshot` lưu giá trị dùng để phát hành. Mã và tên hộ mới có snapshot; khoản cũ chưa có snapshot dùng mã và người liên hệ hiện tại. Với phí xe, `quantity_snapshot` là số biển số khác nhau, `vehicle_days_snapshot` là tổng số ngày gửi cùng loại; `0` là không có ngày gửi, `NULL` dành cho khoản khác và phí xe cũ tính trọn tháng. |

## Thanh toán, đối soát và khoản thu riêng

| Bảng | Lưu gì | Liên hệ chính |
|---|---|---|
| `payments` | Phiếu thu, người nộp, số tiền nhận, số tiền đã cấn, hình thức, mã giao dịch và người ghi nhận. | Mỗi phiếu gắn với một khoản phải thu. `amount` là tiền nhận; `applied_amount` là phần cấn vào khoản đó. `paid_at` là ngày tiền vào dùng cho lịch sử, sao kê và báo cáo tháng; `recorded_at` là thời điểm ghi phiếu và dùng để hiện thông báo đã nhận tiền. Phiếu cũ có thể để trống `recorded_at`. Chứng từ lấy mã căn và người liên hệ từ snapshot của khoản thu, dùng hồ sơ hiện tại khi snapshot cũ còn trống. |
| `payment_reference_locks` | Khóa giao dịch dùng tuần tự hóa việc kiểm tra và ghi mã giao dịch. | Bảng kỹ thuật nội bộ, không phải nghiệp vụ; khóa giúp hai yêu cầu đồng thời không ghi trùng mã. |
| `pending_payment_alerts` | Phiếu thu mới đang chờ từng tài khoản cư dân xác nhận. | Ghi cùng giao dịch với phiếu thu. Khi cư dân xác nhận, chỉ xóa dòng chờ của tài khoản đó. Lịch sử vẫn lấy từ `payments`. |
| `payment_corrections` | Hoàn tiền, hủy phiếu hoặc điều chỉnh cấn trừ, kèm chênh lệch tiền thu, chênh lệch cấn trừ, ngày hiệu lực, lý do và khóa chống lặp. | Không xóa dòng gốc trong `payments`. Báo cáo tháng cộng `cash_delta` vào tháng chứa `effective_date`; số dư phiếu và số tiền đã cấn tính lại theo các dòng chưa hủy hoặc đã điều chỉnh. |
| `bank_transactions` | Dòng tiền vào từ sao kê, mã ngân hàng chuẩn hóa, ngày, số tiền, người chuyển, nội dung và dấu vết đối chiếu. | Mã giao dịch duy nhất. Một dòng có thể gắn với tối đa một phiếu thu; dòng trùng giao dịch nội bộ hoặc chưa đủ xác minh không tự động ghi thu. |
| `transfer_submissions` | Báo chuyển khoản của cư dân cho bất kỳ khoản phải thu còn nợ nào, gồm phí dịch vụ, phí quản lý hoặc khoản tích hợp với hóa đơn tiện ích, cùng kết quả xử lý của kế toán. | Gắn với khoản phải thu và người gửi. Khi xác nhận, mỗi báo cáo gắn với một phiếu thu duy nhất; khi từ chối, lý do được lưu và mã không còn khóa chống trùng. |
| `apartment_credits` | Phần tiền nộp dư còn lại của căn hộ. | Sinh ra từ một phiếu thu; số dư giảm dần khi được dùng cho kỳ sau và thuộc căn hộ khi bàn giao chủ hộ. |
| `credit_applications` | Lần dùng số dư để thanh toán khoản phải thu. | Nối một khoản dư với một khoản phải thu và lưu số tiền đã dùng. |
| `contributions` | Tiền đóng góp tự nguyện đã nhận. | Gắn với căn hộ, loại đóng góp và người ghi nhận; không tạo công nợ bắt buộc. Báo cáo tháng ghi nhận theo `received_on` và gom theo `fee_type_id`. |
| `expenses` | Khoản chi của tòa nhà gồm ngày, hạng mục, mô tả, số tiền và người ghi nhận. | Dùng cho báo cáo tháng theo tháng lịch của ngày chi. |
| `expense_history` | Bản chụp trước và sau mỗi lần sửa khoản chi, người sửa và thời điểm. | Chỉ ghi lịch sử sửa đổi; khoản chi hiện tại nằm ở `expenses`. |
| `contractors` | Nhà thầu, dịch vụ, số điện thoại liên hệ và người tạo. | Số điện thoại nhận số di động, số máy bàn có mã vùng và máy lẻ theo cùng quy tắc với hồ sơ căn hộ. |
| `contractor_expenses` | Liên kết một khoản chi với nhà thầu, người liên kết và thời điểm. | Mỗi khoản chi gắn tối đa một nhà thầu; xóa hoặc sửa liên kết có kiểm tra quyền kế toán. |

## Thông báo cư dân

| Bảng | Lưu gì | Liên hệ chính |
|---|---|---|
| `resident_notices` | Thông báo kỳ thu, nhắc nợ hoặc điều chỉnh lãi trong ứng dụng, mã căn, số tiền tại thời điểm gửi, nội dung chụp và người gửi. | Gắn với căn hộ và kỳ thu. Khóa gửi phân biệt thông báo kỳ thu (`ISSUED`), nhắc nợ theo ngày (`YYYY-MM-DD`) và thông báo điều chỉnh theo quyết định lãi để gửi lại không nhân đôi. Thông báo đã gửi giữ nguyên nội dung gốc. |
| `resident_notice_emails` | Hàng đợi gửi email thông báo cho từng người nhận cùng trạng thái xử lý. | Mỗi lần đẩy email có một dòng; lỗi gửi không xóa thông báo trong ứng dụng. |
| `emergency_notices` | Nội dung cảnh báo khẩn, người gửi và thời điểm gửi. | Gửi tới các căn đang có tài khoản cư dân hoạt động. |
| `emergency_notice_recipients` | Người nhận từng cảnh báo khẩn và thời điểm đã xem hoặc xác nhận. | Nối `emergency_notices` với `app_users`; xác nhận không sửa nội dung cảnh báo. |
| `reminder_schedule` | Trạng thái bật, số ngày giữa các lần nhắc và ngày chạy gần nhất. | Một dòng cấu hình chung cho toàn bộ căn hộ. Kế toán vẫn chạy tay được khi bật tự động. |

## Yêu cầu cư dân và cộng đồng

| Bảng | Lưu gì | Liên hệ chính |
|---|---|---|
| `resident_requests` | Nội dung yêu cầu, phân loại, trạng thái hiện tại, ghi chú xử lý và số phiên bản `revision`. | Mỗi lần cập nhật tăng `revision` thêm 1. Biểu mẫu đang mở trên phiên bản cũ phải tải lại để tránh ghi đè phản hồi mới. Nội dung gốc do cư dân tạo có thể được quản trị viên cập nhật; lịch sử trạng thái nằm ở bảng riêng. |
| `resident_request_events` | Từng lần chuyển trạng thái yêu cầu, người thực hiện, thời điểm và lý do. | Ghi cả lúc tiếp nhận ban đầu và lúc mở lại yêu cầu đã hoàn tất; bắt buộc có lý do khi mở lại. Giữ lịch sử độc lập với nội dung hiện tại. |
| `maintenance_ratings` | Đánh giá số sao và nhận xét của cư dân cho yêu cầu bảo trì đã hoàn tất. | Một đánh giá cho mỗi yêu cầu. Đánh giá vẫn được giữ và hiển thị khi yêu cầu được mở lại. |
| `overnight_guests` | Khách ngủ qua đêm theo căn, ngày đến, ngày đi, trạng thái duyệt và người duyệt. | Ngày đi sau ngày đến; cư dân đăng ký, ban quản trị duyệt hoặc từ chối. |
| `community_polls` | Câu hỏi biểu quyết cộng đồng, người tạo và thời điểm đóng. | Khi đã đóng thì không nhận thêm phiếu. |
| `community_poll_options` | Các phương án trả lời của một biểu quyết. | Mỗi phương án thuộc đúng một biểu quyết. |
| `community_votes` | Lựa chọn của từng căn hộ cho một biểu quyết. | Mỗi căn một phiếu cho mỗi biểu quyết; phương án phải thuộc cùng biểu quyết. |

## Tiện ích vận hành và phí chậm nộp

| Bảng | Lưu gì | Liên hệ chính |
|---|---|---|
| `access_cards` | Thẻ ra vào theo căn, mã thẻ, trạng thái hoạt động, mất, trả hoặc khóa, người đổi và thời điểm cập nhật. | Giữ lịch sử thẻ theo căn; không tự đổi trạng thái thẻ khi căn hộ ngừng hoạt động. |
| `late_fee_policies` | Cấu hình lãi chậm nộp theo loại phí: bật tắt, số ngày ân hạn, lãi suất năm, ngày hiệu lực, căn cứ phê duyệt và người đổi. | Một dòng cho mỗi loại phí; thay đổi được lưu vết theo người thực hiện. |
| `late_fee_decisions` | Quyết định tính hoặc miễn lãi cho một khoản phải thu, gồm gốc, số ngày, tiền lãi, khoản lãi đã ghi và người quyết định. | Mỗi khoản gốc có tối đa một quyết định. Khoản lãi được ghi thành `posted_charge_id` trong kỳ liên quan, không sửa số tiền khoản gốc. |

## Nguyên tắc báo cáo, ngày hạch toán và bàn giao

- Báo cáo tháng tách rõ dòng tiền theo tháng lịch và công nợ theo kỳ thu: tiền thu từ `payments.paid_at` cộng `payment_corrections.cash_delta` theo `effective_date`, đóng góp theo `contributions.received_on`, chi phí theo `expenses.date`. Phải thu và đã thu hồi lấy từ các khoản của kỳ thu được chọn.
- Dòng chi tiết báo cáo gom theo `fee_types.id` và hiển thị mã cùng tên loại phí, nên hai loại phí trùng tên không bị cộng nhầm vào một dòng.
- Mã căn và tên người liên hệ của khoản thu được chụp khi phát hành. Hóa đơn, phiếu thu và báo cáo cũ giữ dữ liệu đã chụp; khoản hoặc chứng từ cũ chưa có snapshot dùng hồ sơ hiện tại. Đổi người liên hệ hoặc bàn giao chủ hộ không viết lại chứng từ đã phát hành.
- Bàn giao chủ hộ chỉ đổi phạm vi xem lịch sử của tài khoản mới theo các mốc trong `household_handovers`; không chuyển quyền sở hữu công nợ hay số dư vốn gắn với căn hộ.
- Chốt sổ kỳ thu ngăn ghi thu, nhắc nợ tự động và phát hành bổ sung cho kỳ đó. Mở lại kỳ cần lý do và lưu trong `billing_period_events`.

## Mối liên hệ tổng quát

```text
apartments ── residents ── residence_changes
     │            └──────── household_accounts
     ├────── vehicles
     ├────── access_cards
     ├────── utility_bills
     ├────── overnight_guests
     ├────── charges ── billing_periods ── billing_period_events
     │            ├──── payments ── payment_corrections
     │            │          └──── apartment_credits ── credit_applications
     │            ├──── transfer_submissions
     │            └──── late_fee_decisions ── late_fee_policies
     ├────── contributions ── contribution_campaigns
     ├────── household_handovers
     ├────── resident_notices ── resident_notice_emails
     └────── resident_requests ── resident_request_events
                  └──────────── maintenance_ratings

fee_types ── fee_rates
     ├────── charges
     ├────── contributions
     └────── late_fee_policies

expenses ── expense_history
    └────── contractor_expenses ── contractors

community_polls ── community_poll_options ── community_votes
emergency_notices ── emergency_notice_recipients
bank_transactions ── payments
```

ERD dạng hình nằm trong [thư mục sơ đồ](../diagram/README.md). Dữ liệu demo nằm trong `database/demo-data.sql`; đổi cấu trúc bảng thì cập nhật schema và quy trình nâng cấp theo.
