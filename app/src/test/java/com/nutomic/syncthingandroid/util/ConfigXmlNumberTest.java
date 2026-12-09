package com.nutomic.syncthingandroid.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.google.gson.Gson;
import com.nutomic.syncthingandroid.model.Folder;
import com.nutomic.syncthingandroid.model.Options;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import java.io.StringReader;
import java.io.StringWriter;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

public class ConfigXmlNumberTest {
    @Test
    public void xmlNumbersRoundTrip() throws Exception {
        String[] values = {
                "10", "0", "-0", "0.125", "1.2345678901234567",
                "1e100", "3.4028236e38", "1.7976931348623157e308",
                "5e-324", "1e-100"
        };
        Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element folder = document.createElement("folder");
        document.appendChild(folder);
        for (int i = 0; i < values.length; i++) {
            double value = ConfigXmlNumber.parse(values[i]);
            folder.setAttribute("value" + i, ConfigXmlNumber.format(value));
        }
        StringWriter xml = new StringWriter();
        TransformerFactory.newInstance().newTransformer()
                .transform(new DOMSource(document), new StreamResult(xml));
        Element restored = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new InputSource(new StringReader(xml.toString()))).getDocumentElement();
        for (int i = 0; i < values.length; i++) {
            assertEquals(values[i], Double.doubleToRawLongBits(ConfigXmlNumber.parse(values[i])),
                    Double.doubleToRawLongBits(ConfigXmlNumber.parse(restored.getAttribute("value" + i))));
        }
        assertEquals("10", restored.getAttribute("value0"));
        assertEquals("0", restored.getAttribute("value1"));
        assertEquals("-0", restored.getAttribute("value2"));
        assertEquals("0.125", restored.getAttribute("value3"));
    }

    @Test
    public void rejectsInvalidAndNonFiniteNumbers() {
        for (String value : new String[]{"NaN", "Infinity", "-Infinity", "1e309", "invalid"}) {
            assertThrows(value, NumberFormatException.class, () -> ConfigXmlNumber.parse(value));
        }
        for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> ConfigXmlNumber.format(value));
        }
    }

    @Test
    public void jsonModelsPreserveDoublePrecisionAndRange() {
        Gson gson = new Gson();
        Folder folder = gson.fromJson("{\"fsWatcherDelayS\":1.2345678901234567,"
                + "\"fsWatcherTimeoutS\":1e100,\"pullerDelayS\":0.125,"
                + "\"minDiskFree\":{\"value\":1e100,\"unit\":\"B\"}}", Folder.class);
        Folder restored = gson.fromJson(gson.toJson(folder), Folder.class);
        assertEquals(1.2345678901234567, restored.fsWatcherDelayS, 0);
        assertEquals(1e100, restored.fsWatcherTimeoutS, 0);
        assertEquals(0.125, restored.pullerDelayS, 0);
        assertEquals(1e100, restored.minDiskFree.value, 0);

        Options options = gson.fromJson("{\"minHomeDiskFree\":{\"value\":1e100,\"unit\":\"B\"}}",
                Options.class);
        Options restoredOptions = gson.fromJson(gson.toJson(options), Options.class);
        assertEquals(1e100, restoredOptions.minHomeDiskFree.value, 0);
    }
}
