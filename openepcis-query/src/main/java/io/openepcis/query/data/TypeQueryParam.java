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
package io.openepcis.query.data;

public class TypeQueryParam extends QueryParam {

  private transient String typeValue;
  private transient java.util.List<String> typeValues;

  public TypeQueryParam(String paramName, Object value, String uriPrefix, String type) {
    super(paramName, value);
    this.typeValue = getTypeValue(uriPrefix, type);
    // A bare CBV word is also matched in its URN form: events stored before asBareString was
    // filled carry the standard type in asURN only
    this.typeValues = typeValue.indexOf(':') < 0 && uriPrefix != null && !uriPrefix.isBlank()
        ? java.util.List.of(typeValue, uriPrefix + typeValue)
        : java.util.List.of(typeValue);
  }

  /** The type as written and, for a bare CBV word, its URN form. */
  public java.util.List<String> getTypeValues() {
    return typeValues;
  }

  /**
   * The type is everything after the family prefix ({@code EQ_source_}, {@code EQ_destination_},
   * {@code EQ_bizTransaction_}), as the client wrote it: {@code owning_party},
   * {@code urn:epcglobal:cbv:sdt:owning_party} or a user-defined URI. It is matched against the
   * stored type in the same notation, so no form is converted here.
   */
  private String getTypeValue(String uriPrefix, String key) {
    final int familyEnd = key.indexOf('_', key.indexOf('_') + 1);
    return familyEnd < 0 ? key : key.substring(familyEnd + 1);
  }

  public String getTypeValue() {
    return typeValue;
  }

  @Override
  public int hashCode() {
    final int prime = 31;
    int result = super.hashCode();
    result = prime * result + ((typeValue == null) ? 0 : typeValue.hashCode()) + super.hashCode();
    return result;
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) return true;
    if (!super.equals(obj)) return false;
    if (getClass() != obj.getClass()) return false;
    TypeQueryParam other = (TypeQueryParam) obj;
    if (typeValue == null) {
      if (other.typeValue != null) return false;
    } else if (!typeValue.equals(other.typeValue)) return false;
    return super.equals(obj);
  }
}
