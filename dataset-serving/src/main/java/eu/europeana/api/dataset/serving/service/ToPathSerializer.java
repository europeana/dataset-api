package eu.europeana.api.dataset.serving.service;

import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializerBase;

public class ToPathSerializer extends ToStringSerializerBase {

    public final static ToPathSerializer instance = new ToPathSerializer();

    public ToPathSerializer() { super(Object.class); }

    public ToPathSerializer(Class<?> handledType) {
        super(handledType);
    }

    @Override
    public final String valueToString(Object value) {
        return "/" + value.toString();
    }
}
