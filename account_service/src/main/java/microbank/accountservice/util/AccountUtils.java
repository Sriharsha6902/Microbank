package microbank.accountservice.util;

import microbank.common.util.SnowFlakeGen;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AccountUtils {
    private final SnowFlakeGen snowFlakeGen;

    public AccountUtils(@Value("${snowflake.node-id:1}") long nodeId) {
        this.snowFlakeGen = new SnowFlakeGen(nodeId);
    }

    public String createAccountId() {
        return "ACC" + snowFlakeGen.createEntityId();
    }
}
