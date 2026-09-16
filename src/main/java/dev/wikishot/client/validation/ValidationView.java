package dev.wikishot.client.validation;

enum ValidationView {

    NORTH_EAST("north-east", 45.0F),
    NORTH_WEST("north-west", 135.0F),
    SOUTH_WEST("south-west", 225.0F),
    SOUTH_EAST("south-east", 315.0F);

    final String fileName;
    final float yaw;

    ValidationView(String fileName, float yaw) {
        this.fileName = fileName;
        this.yaw = yaw;
    }
}
