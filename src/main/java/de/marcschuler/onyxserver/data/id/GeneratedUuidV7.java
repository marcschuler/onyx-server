package de.marcschuler.onyxserver.data.id;

import org.hibernate.annotations.IdGeneratorType;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Lets Hibernate assign a version 7 UUID (sortable by creation time, see {@link UuidV7}) on insert:
 * <pre>{@code
 * @Id
 * @GeneratedUuidV7
 * private UUID id;
 * }</pre>
 * Only for ids that are never set in code. If the id is needed before the entity is saved
 * (or it is never saved, like temporary messages), assign {@link UuidV7#generate()} in code instead.
 */
@IdGeneratorType(UuidV7Generator.class)
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface GeneratedUuidV7 {
}
