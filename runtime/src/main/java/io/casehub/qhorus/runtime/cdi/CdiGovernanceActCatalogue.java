package io.casehub.qhorus.runtime.cdi;

import io.casehub.qhorus.api.governance.BuiltInGovernanceActs;
import io.casehub.qhorus.runtime.governance.DefaultGovernanceActCatalogue;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class CdiGovernanceActCatalogue extends DefaultGovernanceActCatalogue {

    public CdiGovernanceActCatalogue() {
        super(BuiltInGovernanceActs.ALL);
    }
}
