package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import org.junit.jupiter.api.Test;

import javax.validation.Validation;
import javax.validation.Validator;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactorLayerValidationFormTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void horizonsMustUseBoundedCountAndTradingDayRange() {
        FactorLayerValidationForm form = new FactorLayerValidationForm();
        assertTrue(validator.validate(form).isEmpty());

        form.setHorizons(Collections.emptyList());
        assertFalse(validator.validate(form).isEmpty());

        form.setHorizons(Arrays.asList(1, 5, 10, 20, 60));
        assertFalse(validator.validate(form).isEmpty());

        form.setHorizons(Arrays.asList(0, 61));
        assertTrue(validator.validate(form).size() >= 2);
    }
}
