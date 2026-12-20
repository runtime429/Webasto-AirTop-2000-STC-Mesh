package de.vito.fernwaerme;
import java.io.IOException;

interface Link extends AutoCloseable {
    void send(byte[] b)throws IOException;
    int read(byte[] b)throws IOException;
    default int signal(){return 0;}
    void close();
}
