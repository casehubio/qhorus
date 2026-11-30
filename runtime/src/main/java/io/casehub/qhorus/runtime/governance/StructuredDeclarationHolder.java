package io.casehub.qhorus.runtime.governance;

import io.casehub.qhorus.api.governance.StructuredDeclaration;
import jakarta.enterprise.context.RequestScoped;

@RequestScoped
public class StructuredDeclarationHolder {

    private StructuredDeclaration declaration;

    public void set(StructuredDeclaration declaration) {
        this.declaration = declaration;
    }

    public StructuredDeclaration get() {
        return declaration;
    }

    public void clear() {
        this.declaration = null;
    }
}
