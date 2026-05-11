package uk.edge.donations.core.payment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExpressionEvaluatorTest {
    @Test
    fun evaluatesSimpleAddition() {
        assertEquals(1575L, ExpressionEvaluator.evaluateToMinorUnits("12.50+3.25"))
    }

    @Test
    fun respectsOperatorPrecedence() {
        assertEquals(700L, ExpressionEvaluator.evaluateToMinorUnits("5+1*2"))
    }

    @Test
    fun returnsNullForInvalidExpressions() {
        assertNull(ExpressionEvaluator.evaluateToMinorUnits("2+bad"))
    }
}
