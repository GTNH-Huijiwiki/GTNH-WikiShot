package dev.wikishot.client.render;

@FunctionalInterface
public interface RenderCallback {

    void render() throws Exception;
}
