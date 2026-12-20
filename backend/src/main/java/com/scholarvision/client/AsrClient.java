package com.scholarvision.client;

import java.nio.file.Path;

public interface AsrClient {
    String transcribe(Path audio);
}
