package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.InventoryRevaluation;
import org.springframework.stereotype.Component;

/** The revaluation port that ships with Controlling: it refuses. Materials and Finance register the real one as an adapter; callers use the first that answers available(). */
@Component
public class CoFailClosedRevaluation extends InventoryRevaluation.FailClosed {}
