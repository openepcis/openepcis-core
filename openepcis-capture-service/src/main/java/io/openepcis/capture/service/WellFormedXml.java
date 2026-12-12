/*
 * Copyright 2022-2026 benelog GmbH & Co. KG
 *
 *     Licensed under the Apache License, Version 2.0 (the "License");
 *     you may not use this file except in compliance with the License.
 *     You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *     Unless required by applicable law or agreed to in writing, software
 *     distributed under the License is distributed on an "AS IS" BASIS,
 *     WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *     See the License for the specific language governing permissions and
 *     limitations under the License.
 */
package io.openepcis.capture.service;

import io.openepcis.constants.EPCIS;
import io.openepcis.service.util.SpooledBody;
import io.smallrye.mutiny.Uni;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Reads an XML document to its end without building anything, to learn whether it is well-formed
 * before a capture is accepted. DTDs and external entities stay off: the check must not fetch or
 * expand anything the client put into the document.
 */
final class WellFormedXml {

  private static final XMLInputFactory FACTORY = XMLInputFactory.newFactory();

  static {
    FACTORY.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    FACTORY.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
  }

  private WellFormedXml() {}

  /**
   * A spooled capture body checked; a broken one, or one with more than {@code limit} events, is
   * discarded and fails with the parser's error or a CaptureLimitExceededException.
   */
  static Uni<Void> check(final SpooledBody spooled, final int limit) {
    try (InputStream in = spooled.open()) {
      if (check(in, limit) > limit) {
        spooled.discard();
        return Uni.createFrom().failure(CaptureJSONEventService.tooManyEvents(limit));
      }
      return Uni.createFrom().voidItem();
    } catch (IOException | XMLStreamException e) {
      spooled.discard();
      return Uni.createFrom().failure(e);
    }
  }

  /**
   * Reads to the end, or until more than {@code limit} events are seen, and returns the events
   * counted: the children of EventList, those of an EPCIS 1.2 {@code <extension>} in it included.
   * Throws the parser's {@link XMLStreamException} at the first place the document breaks.
   */
  static int check(final InputStream in, final int limit) throws XMLStreamException, IOException {
    final XMLStreamReader reader = FACTORY.createXMLStreamReader(in);
    try {
      final Deque<String> open = new ArrayDeque<>();
      int events = 0;
      while (reader.hasNext()) {
        final int type = reader.next();
        if (type == XMLStreamConstants.START_ELEMENT) {
          final String parent = open.peek();
          final String grandParent = open.size() > 1 ? open.toArray(new String[0])[1] : null;
          final String name = reader.getLocalName();
          final boolean event = (EPCIS.EVENT_LIST.equals(parent) && !EPCIS.EXTENSION.equals(name))
              || (EPCIS.EXTENSION.equals(parent) && EPCIS.EVENT_LIST.equals(grandParent));
          if (event && ++events > limit) {
            return events;
          }
          open.push(name);
        } else if (type == XMLStreamConstants.END_ELEMENT) {
          open.pop();
        }
      }
      return events;
    } finally {
      reader.close();
    }
  }
}
