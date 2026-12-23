package com.bluemoon.ui;

import com.google.zxing.WriterException;
import com.bluemoon.model.Domain.AppUser;
import com.bluemoon.model.Domain.ChargeSummary;
import com.bluemoon.model.Domain.Role;
import com.bluemoon.model.TransferSubmission;
import com.bluemoon.model.TransferSubmission.Status;
import com.bluemoon.service.TransferService;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputControl;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;

final class TransferView extends VBox {
    private final TransferService service;
    private final AppUser user;
    private final PagedTable<TransferSubmission> table = new PagedTable<>();
    private final ComboBox<String> statusFilter = new ComboBox<>();
    private final SimpleBooleanProperty loading = new SimpleBooleanProperty();
    private final Label tableStatus = Ui.label("", "muted");
    private List<TransferSubmission> submissions = List.of();

    TransferView(TransferService service, AppUser user) {
        this.service = service;
        this.user = user;
        boolean canReview = user.role() == Role.ACCOUNTANT;
        var refresh = Ui.button("Làm mới", false);
        refresh.setOnAction(event -> load());
        refresh.disableProperty().bind(loading);
        statusFilter.getItems().setAll("Tất cả", label(Status.PENDING), label(Status.CONFIRMED), label(Status.REJECTED));
        statusFilter.getStyleClass().add("bm-input");
        statusFilter.setAccessibleText("Lọc theo trạng thái");
        statusFilter.setValue(canReview ? label(Status.PENDING) : "Tất cả");
        statusFilter.setOnAction(event -> applyFilter());
        setSpacing(18);
        var instructions = Ui.label(canReview ? "Kiểm tra mã, ngày và số tiền trên sao kê trước khi xác nhận."
                : "Chỉ báo chuyển khoản cho kỳ đang mở. Kỳ đã chốt sổ cần liên hệ Ban quản trị.", "bm-muted");
        instructions.setWrapText(true);
        getChildren().addAll(instructions, Ui.tableCard(table, Ui.toolbar(statusFilter, refresh)));
        table.setPlaceholder(Ui.empty(tableStatus));
        table.setSelectionModel(null);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.getColumns().add(Ui.textColumn("Căn hộ", 78, 90, TransferSubmission::apartmentCode));
        table.getColumns().add(Ui.textColumn("Khoản thu", 150, 200, row -> row.feeName() + " · " + row.period()));
        table.getColumns().add(Ui.textColumn("Người chuyển", 130, 160, TransferSubmission::payerName));
        table.getColumns().add(Ui.dateColumn("Ngày chuyển", 105, 120, row -> row.transferredOn()));
        var amount = Ui.<TransferSubmission>moneyColumn("Số tiền", TransferSubmission::amount);
        amount.setPrefWidth(130);
        table.getColumns().add(amount);
        table.getColumns().add(Ui.textColumn("Mã giao dịch", 120, 150, TransferSubmission::reference));
        table.getColumns().add(Ui.textColumn("Trạng thái", 110, canReview ? 185 : 125,
                row -> row.statement() == null ? label(row.status()) : "Có sao kê · Chờ xác nhận"));
        table.getColumns().add(Ui.textColumn("Lý do từ chối", 140, 200, row -> row.reviewNote() == null ? "—" : row.reviewNote()));
        if (canReview) {
            var review = Ui.<TransferSubmission>actionColumn("Thao tác", row -> {
                if (row.status() != Status.PENDING) return new Label(row.paymentId() == null ? "" : "Phiếu #" + row.paymentId());
                Button button = Ui.button("Đối chiếu", false);
                button.setOnAction(event -> Ui.runInBackground(() -> service.list(user), rows -> rows.stream()
                        .filter(current -> current.id() == row.id() && current.status() == Status.PENDING)
                        .findFirst().ifPresentOrElse(this::review, this::load), failure -> Ui.error("Không tải được dư nợ", failure)));
                return button;
            });
            table.getColumns().add(review);
        }
        load();
    }

    static void submit(Window owner, TransferService service, AppUser resident, ChargeSummary charge, Runnable refresh) {
        var dialog = new Dialog<ButtonType>();
        dialog.initOwner(owner);
        dialog.setHeaderText(charge.apartmentCode() + " · " + charge.feeName() + " · " + charge.period());
        var pane = dialog.getDialogPane();
        pane.setPrefWidth(440);
        var close = new ButtonType("Đóng", ButtonBar.ButtonData.CANCEL_CLOSE);
        pane.getButtonTypes().add(close);
        var content = new VBox(10);
        content.setAlignment(javafx.geometry.Pos.CENTER);
        var qr = PaymentQr.configured().filter(value -> PaymentQr.supportsAmount(charge.balance()));
        dialog.setTitle(qr.isPresent() ? "Mã QR chuyển khoản" : "Chuyển khoản");
        String reference = PaymentQr.reference(charge.id());
        if (qr.isPresent()) {
            try {
                var image = new ImageView(qr.get().image(charge.id(), charge.balance()));
                image.setAccessibleText(dialog.getTitle() + " " + reference);
                content.getChildren().add(image);
            } catch (WriterException exception) {
                Ui.error("Không tạo được mã QR", exception);
                return;
            }
        }
        var status = AuthLayout.wrapped(TransferService.QR_MESSAGE, "bm-help");
        content.getChildren().addAll(AuthLayout.wrapped(PaymentQr.bankInformation(), "bm-help"),
                new Label(Ui.money(charge.balance()) + " · Nội dung " + reference), status);
        pane.setContent(content);
        if (qr.isPresent() && service.automaticQr()) {
            dialog.setOnShown(event -> Ui.runInBackground(() -> service.awaitQr(resident, charge.id(), charge.balance()),
                    receipt -> {
                        dialog.close();
                        refresh.run();
                    }, failure -> {
                        status.setText(transferError(failure));
                        refresh.run();
                    }));
        } else {
            var send = new ButtonType("Tôi đã chuyển khoản", ButtonBar.ButtonData.OK_DONE);
            pane.getButtonTypes().addFirst(send);
            pane.lookupButton(send).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
                event.consume();
                Ui.submitInBackground(dialog, send, "Đang gửi…", () -> {
                    service.reportQr(resident, charge.id(), charge.balance());
                    return null;
                }, ignored -> Ui.info("Đã gửi đối chiếu", "Xem trạng thái trong mục Chuyển khoản."),
                        failure -> status.setText(transferError(failure)));
            });
        }
        dialog.showAndWait();
    }

    private static String transferError(Throwable failure) {
        return failure instanceof IllegalArgumentException || failure instanceof IllegalStateException
                ? failure.getMessage() : "Không cập nhật được giao dịch. Vui lòng kiểm tra lịch sử nộp tiền.";
    }

    private void load() {
        loading.set(true);
        submissions = List.of();
        table.clearRows();
        tableStatus.setText("Đang tải chuyển khoản…");
        Ui.runInBackground(() -> service.list(user), rows -> {
            submissions = rows;
            tableStatus.setText("Không có chuyển khoản phù hợp.");
            applyFilter();
            loading.set(false);
        }, failure -> {
            tableStatus.setText("Không tải được chuyển khoản. Bấm Làm mới để thử lại.");
            loading.set(false);
        });
    }

    private void applyFilter() {
        String filter = statusFilter.getValue();
        table.setRows(submissions.stream().filter(row -> "Tất cả".equals(filter) || label(row.status()).equals(filter)).toList());
    }

    private void review(TransferSubmission row) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(getScene().getWindow());
        dialog.setTitle("Đối chiếu chuyển khoản");
        dialog.setHeaderText(row.apartmentCode() + " · " + row.feeName() + " · " + row.period());
        var approve = new ButtonType("Đã đối chiếu và xác nhận", ButtonBar.ButtonData.OK_DONE);
        var reject = new ButtonType("Từ chối", ButtonBar.ButtonData.OTHER);
        dialog.getDialogPane().getButtonTypes().setAll(approve, reject, ButtonType.CANCEL);
        var reason = new TextArea();
        reason.setPrefRowCount(2);
        reason.setWrapText(true);
        var error = Ui.label("", "inline-error");
        error.setWrapText(true);
        dialog.getDialogPane().setPrefWidth(500);
        reason.getStyleClass().add("bm-input");
        var summary = AuthLayout.wrapped(Ui.money(row.amount()) + " · " + Ui.date(row.transferredOn())
                + " · " + row.payerName(), "section-title");
        var bankReference = new TextArea(row.reference());
        bankReference.getStyleClass().add("bm-input");
        bankReference.setEditable(false);
        bankReference.setWrapText(true);
        var content = new VBox(10, summary, AuthLayout.wrapped(TransferSubmission.allocation(row.amount(), row.balance()),
                "bm-strong"), field("Mã giao dịch ngân hàng", bankReference));
        if (row.statement() != null) content.getChildren().add(AuthLayout.wrapped(row.statement().label(), "bm-strong"));
        content.getChildren().addAll(field("Lý do nếu từ chối", reason), error);
        dialog.getDialogPane().setContent(content);
        for (ButtonType action : List.of(approve, reject)) {
            dialog.getDialogPane().lookupButton(action).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
                event.consume();
                String rejectionReason = reason.getText();
                error.setText("");
                Ui.submitInBackground(dialog, action, "Đang cập nhật…", () -> {
                    if (action == approve) service.confirm(user, row.id(),
                            row.statement() == null ? null : row.statement().transactionId(), row.balance());
                    else service.reject(user, row.id(), rejectionReason);
                    return null;
                }, ignored -> {}, failure -> error.setText(failure instanceof IllegalArgumentException || failure instanceof IllegalStateException
                        ? failure.getMessage() : "Không cập nhật được giao dịch. Vui lòng thử lại."));
            });
        }
        if (dialog.showAndWait().filter(action -> action == approve || action == reject).isPresent()) load();
    }

    private static VBox field(String name, TextInputControl input) {
        var label = Ui.label(name, "bm-field-label");
        label.setLabelFor(input);
        var field = new VBox(4, label, input);
        field.getStyleClass().add("bm-field");
        return field;
    }

    private static String label(Status status) {
        return switch (status) {
            case PENDING -> "Chờ xác nhận";
            case CONFIRMED -> "Đã xác nhận";
            case REJECTED -> "Bị từ chối";
        };
    }

}
