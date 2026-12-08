package io.casehub.qhorus.runtime.governance;

import io.casehub.platform.api.nlp.NormalisedText;
import io.casehub.platform.api.nlp.TextNormaliser;

import java.util.Set;

public final class WhitespaceTextNormaliser implements TextNormaliser {

    @Override
    public NormalisedText normalise(final String text) {
        String canonical = text.strip().replaceAll("\\s+", " ");
        return new NormalisedText(canonical, Set.of());
    }
}
