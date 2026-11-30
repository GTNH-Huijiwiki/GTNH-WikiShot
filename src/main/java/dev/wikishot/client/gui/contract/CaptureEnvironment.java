package dev.wikishot.client.gui.contract;

/** Temporary client state that holds while a structure's geometry is recorded; closing it restores the client. */
public interface CaptureEnvironment extends AutoCloseable {

    @Override
    void close();
}
