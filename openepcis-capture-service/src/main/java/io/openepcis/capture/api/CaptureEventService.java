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
package io.openepcis.capture.api;

import io.openepcis.capture.context.CaptureContext;
import io.openepcis.constants.EPCISFormat;
import io.openepcis.constants.EPCISVersion;
import io.openepcis.model.dto.InvalidEPCISEventInfo;
import io.openepcis.model.epcis.EPCISEvent;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Collection;
import java.util.List;

public interface CaptureEventService {

  Integer getCaptureLimit();

  Double getCaptureFileSizeLimit();

  EPCISVersion getEPCISVersionMin();

  EPCISVersion getEPCISVersionMax();

  EPCISVersion getEPCISVersion();

  Collection<EPCISFormat> getSupportedEPCISFormats();

  default boolean isSupported(EPCISFormat format, EPCISVersion version) {
    return version.compareTo(getEPCISVersionMin()) >= 0
        && version.compareTo(getEPCISVersionMax()) <= 0
        && getSupportedEPCISFormats().contains(format);
  }

  Uni<CaptureContext> captureDocument(InputStream in, CaptureContext captureContext);

  /**
   * Captures a document that arrives as a stream of bytes, typically the HTTP body as Vert.x
   * delivers it, without a thread waiting for the next piece.
   */
  Uni<CaptureContext> captureDocument(Multi<ByteBuffer> body, CaptureContext captureContext);

  Uni<EPCISEvent> captureSingleEvent(String epcisDocument, CaptureContext captureContext);

  Uni<List<InvalidEPCISEventInfo>> validateCaptureDocument(InputStream captureString)
      throws IOException;

  /**
   * Validates a document that arrives as a stream of bytes, typically the HTTP body as Vert.x
   * delivers it. No thread waits for the next piece of the body: the parser takes each piece as
   * it comes, so a large document sent slowly cannot park a request.
   *
   * @param body the document, piece by piece
   * @return the problems found, empty when the document is valid
   */
  Uni<List<InvalidEPCISEventInfo>> validateCaptureDocument(Multi<ByteBuffer> body);
}
