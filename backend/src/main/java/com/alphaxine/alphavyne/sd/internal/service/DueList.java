package com.alphaxine.alphavyne.sd.internal.service;

import java.time.LocalDate;
import java.util.Map;

/** The list of deliveries that are due for billing (an interface so that readers of it can take it lazily and break a construction cycle with the document engine). */
public interface DueList {
    Map<String, Object> dueList(String company, LocalDate asOf, String customer);
}
