package de.marcschuler.onyxserver;

import org.apache.commons.lang3.RandomStringUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

public class Util {

    public static final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * See the other reorder function
     *
     * @param list     the list
     * @param element  the element in the list
     * @param newOrder the new order
     * @param <T>      any element
     */
    public static <T> void reorder(List<T> list, T element, int newOrder) {
        var index = list.indexOf(element);
        reorder(list, index, newOrder);
    }

    /**
     * Moves an element to a new order
     *
     * @param list         the list
     * @param currentOrder the current index
     * @param newOrder     the wanted index
     * @param <T>          any element
     */
    public static <T> void reorder(List<T> list, int currentOrder, int newOrder) {
        if (currentOrder < 0 || currentOrder >= list.size() || newOrder < 0 || newOrder >= list.size())
            throw new IndexOutOfBoundsException("Invalid indices [" + currentOrder + ", " + newOrder + "], must be in range [0," + (list.size() - 1) + "]");
        if (currentOrder == newOrder)
            return;
        var obj = list.remove(currentOrder);
        list.add(newOrder, obj);
    }

    public static String randomCode(int length) {
        return RandomStringUtils.secureStrong().nextAlphanumeric(length);
    }

    public static final <T> Optional<T> firstOptional(Optional<T>... optionals) {
        for (var optional : optionals) {
            if (optional.isPresent())
                return optional;
        }
        return Optional.empty();
    }
}
