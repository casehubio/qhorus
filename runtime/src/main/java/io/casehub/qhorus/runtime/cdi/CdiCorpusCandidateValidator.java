package io.casehub.qhorus.runtime.cdi;

import io.casehub.qhorus.runtime.config.QhorusConfig;
import io.casehub.qhorus.runtime.governance.CorpusCandidateValidator;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CdiCorpusCandidateValidator extends CorpusCandidateValidator {

    @Inject
    public CdiCorpusCandidateValidator(QhorusConfig config) {
        super(config.governance().corpusExpansion().qualityThreshold());
    }

    CdiCorpusCandidateValidator() {
        super(0.8);
    }
}
