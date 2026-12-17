package com.vigil.checking;

import java.io.IOException;

final class ProbeRejectedException extends IOException {
    ProbeRejectedException() {
        super("Probe rejected by the egress policy.");
    }
}
