package com.airradar;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class AirRadarApp extends Application {

    @Override
    public void start(Stage stage) {

        MainController controller = new MainController();

        Scene scene = new Scene(controller.createView(), 1400, 850);

        scene.getStylesheets().add(
                getClass().getResource("/com/airradar/main.css").toExternalForm()
        );

        stage.setTitle("AIR RADAR - Live Aircraft Monitoring");
        stage.setMinWidth(1100);
        stage.setMinHeight(700);
        stage.setScene(scene);
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
