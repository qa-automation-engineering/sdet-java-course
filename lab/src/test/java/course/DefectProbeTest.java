package course;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
/** Run with -Dlab.defect=... to obtain a real failing regression, not a compiler error. */
class DefectProbeTest {
    Shop shop(){return new Shop(10,System.getProperty("lab.defect","none"));}
    @Test void priceRule(){assertEquals(300,shop().create("probe",3).total());}
    @Test void retryRule(){var s=shop();var first=s.create("probe",2);assertEquals(first.id(),s.create("probe",2).id());assertEquals(8,s.stock());}
    @Test void cancellationRule(){var s=shop();s.cancel(s.create("probe",2).id());assertEquals(10,s.stock());}
}
