package dev.wikishot.client.render;

public final class Bounds3d {

    public final double minX;
    public final double minY;
    public final double minZ;
    public final double maxX;
    public final double maxY;
    public final double maxZ;

    public Bounds3d(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (maxX <= minX || maxY <= minY || maxZ <= minZ) {
            throw new IllegalArgumentException("Bounds must have positive size on every axis");
        }
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
    }

    public double centerX() {
        return (minX + maxX) * 0.5D;
    }

    public double centerY() {
        return (minY + maxY) * 0.5D;
    }

    public double centerZ() {
        return (minZ + maxZ) * 0.5D;
    }

    public double sizeX() {
        return maxX - minX;
    }

    public double sizeY() {
        return maxY - minY;
    }

    public double sizeZ() {
        return maxZ - minZ;
    }
}
