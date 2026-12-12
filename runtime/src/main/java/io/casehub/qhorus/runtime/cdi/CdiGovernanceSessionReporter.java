package io.casehub.qhorus.runtime.cdi;

import io.casehub.platform.api.nlp.IntentSessionReporter;
import io.casehub.qhorus.runtime.governance.GovernanceSessionReporter;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiGovernanceSessionReporter extends GovernanceSessionReporter {

    @Inject
    public CdiGovernanceSessionReporter(Instance<IntentSessionReporter> sessionReporterInstance) {
        super(sessionReporterInstance.isResolvable() ? sessionReporterInstance.get() : null);
    }

    CdiGovernanceSessionReporter() {
        super();
    }
}
