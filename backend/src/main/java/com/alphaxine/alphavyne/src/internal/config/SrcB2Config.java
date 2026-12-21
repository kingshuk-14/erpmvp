package com.alphaxine.alphavyne.src.internal.config;

import static com.alphaxine.alphavyne.src.api.SrcB2.*;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B2 switches of Sourcing. All default OFF (the opening quorum and the cost of capital default to 2 and 0). */
@Component
public class SrcB2Config implements ConfigKeyProvider {
    private static ConfigKeySpec b(String k, String d) { return new ConfigKeySpec(k, ValueType.BOOLEAN, d + " Off by default.", false); }

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                b(CFG_SEALED, "Events marked sealed hide their bids from the buyers until the required number of different people have recorded the opening (SRC-007)."),
                new ConfigKeySpec(CFG_OPEN_QUORUM, ValueType.NUMBER, "How many different people must record the opening of the bids of a sealed event (SRC-007).", 2L),
                b(CFG_TCO, "The comparison uses the total cost of ownership: bid total plus freight, duty, other cost and the cost of the payment days (SRC-010)."),
                new ConfigKeySpec(CFG_COST_OF_CAPITAL, ValueType.NUMBER, "Yearly cost of capital in basis points that values the days to pay in the total cost of ownership (SRC-010).", 0L),
                b(CFG_TEAM, "Evaluator scoring: submitted scores of the evaluation team (weighted, without declared conflicts) replace the single technical score (SRC-012)."),
                b(CFG_BAFO, "A closed event can go into another round for best and final offers (SRC-014)."),
                b(CFG_ATTEST, "Opening bids and submitting evaluator scores need a valid NDA and conflict-of-interest attestation of the person; a supplier bid needs the supplier's NDA (SRC-053)."),
                b(CFG_REG_REQ, "A registration cannot be approved until the documents its category and country require are verified (SRC-018)."),
                b(CFG_CONTRACT, "Contract controls: master/child validity, value cap and amendments with version history (SRC-035, SRC-037)."));
    }
}
