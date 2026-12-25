package src.gui;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;
import src.client.HttpApiClient;

public class Gui extends Application {
    private HttpApiClient api;
    private ProductController controller;

    @Override
    public void start(Stage primaryStage) {
        String address = getParameters().getNamed().getOrDefault("server",
                System.getenv().getOrDefault("CATALOG_URL", "http://127.0.0.1:8089"));
        try {
            api = new HttpApiClient(address);
        } catch (IllegalArgumentException ex) {
            Dialogs.showError(primaryStage, "Адрес сервера", "Проверьте адрес, например --server=http://127.0.0.1:8089");
            javafx.application.Platform.exit();
            return;
        }
        controller = new ProductController(primaryStage, api);
        Scene scene = new Scene(controller.getView(), 1600, 800);
        primaryStage.setTitle("Управление товарами — B-дерево 4-го порядка");
        primaryStage.setScene(scene);
        primaryStage.show();
        controller.connect();
    }

    @Override
    public void stop() {
        if (controller != null) controller.close();
        if (api != null) api.close();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
