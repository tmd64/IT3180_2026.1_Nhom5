package com.bluemoon.ui;

import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.scene.control.CheckBox;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;

/** TableView holds one page. Supply a loader for database-backed lists. */
final class PagedTable<T> extends TableView<T> {
    final ResultPager pager;
    private final int pageSize;
    private List<T> source = List.of();
    private List<T> sorted = List.of();
    private final ObservableList<T> selected = FXCollections.observableArrayList();
    private boolean changingPage;

    PagedTable() {
        this(ResultPager.SIZE);
    }

    PagedTable(int pageSize) {
        this(pageSize, null);
    }

    PagedTable(java.util.function.IntConsumer load) {
        this(ResultPager.SIZE, load);
    }

    private PagedTable(int pageSize, java.util.function.IntConsumer load) {
        Ui.styleTable(this);
        this.pageSize = pageSize;
        pager = new ResultPager(load == null ? this::show : load, pageSize);
        pager.show(0, 0);
        pager.disableProperty().bind(disabledProperty());
        // Replace the page before JavaFX snapshots selection indices for its in-place sort.
        setOnSort(event -> {
            event.consume();
            sorted = getComparator() == null ? source : source.stream().sorted(getComparator()).toList();
            var model = getSelectionModel();
            T current = model != null && model.getSelectionMode() == SelectionMode.SINGLE ? model.getSelectedItem() : null;
            show(0);
            if (current != null && getItems().contains(current)) model.select(current);
        });
    }

    VBox inDialog(double height) {
        var box = new VBox(this, pager);
        box.setPrefHeight(height);
        VBox.setVgrow(this, Priority.ALWAYS);
        return box;
    }

    void setRows(List<T> rows) {
        source = List.copyOf(rows);
        selected.clear();
        if (getSelectionModel() != null) getSelectionModel().clearSelection();
        sort();
    }

    void clearRows() {
        source = sorted = List.of();
        selected.clear();
        setPage(0, 0, List.of());
    }

    List<T> allRows() {
        return sorted;
    }

    ObservableList<T> enableMultipleSelection() {
        var model = getSelectionModel();
        model.setSelectionMode(SelectionMode.MULTIPLE);
        model.getSelectedItems().addListener((ListChangeListener<T>) change -> {
            if (changingPage) return;
            selected.removeAll(getItems());
            selected.addAll(model.getSelectedItems());
        });
        var choose = new TableColumn<T, Void>("Chọn");
        choose.setSortable(false);
        choose.setMinWidth(60);
        choose.setMaxWidth(64);
        choose.setCellFactory(column -> new TableCell<>() {
            private final CheckBox box = new CheckBox();
            {
                box.setOnAction(event -> {
                    if (box.isSelected()) model.select(getIndex());
                    else model.clearSelection(getIndex());
                });
                tableRowProperty().flatMap(row -> row.selectedProperty()).orElse(false)
                        .addListener((obs, old, value) -> box.setSelected(value));
            }
            @Override protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                box.setAccessibleText("Chọn dòng " + (getIndex() + 1));
                box.setSelected(model.isSelected(getIndex()));
                setGraphic(empty ? null : box);
            }
        });
        getColumns().add(0, choose);
        var clear = Ui.button("Bỏ chọn", false);
        clear.textProperty().bind(Bindings.size(selected).asString("Bỏ chọn (%d)"));
        clear.disableProperty().bind(Bindings.isEmpty(selected));
        clear.setOnAction(event -> {
            selected.clear();
            model.clearSelection();
        });
        pager.getChildren().add(pager.getChildren().size() - 2, clear);
        return selected;
    }

    void selectAllRows() {
        selected.setAll(sorted);
        show(pager.index());
    }

    private void show(int index) {
        int from = index * pageSize;
        setPage(index, sorted.size(), sorted.subList(from, Math.min(from + pageSize, sorted.size())));
    }

    void setPage(int index, long total, List<T> rows) {
        changingPage = true;
        try {
            var model = getSelectionModel();
            if (model != null) model.clearSelection();
            getItems().setAll(rows);
            if (!selected.isEmpty()) {
                for (int i = 0; i < getItems().size(); i++) {
                    if (selected.contains(getItems().get(i))) model.select(i);
                }
            }
            if (!getItems().isEmpty()) scrollTo(0);
            pager.show(index, total);
        } finally {
            changingPage = false;
        }
    }
}
