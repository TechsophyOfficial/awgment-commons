package com.techsophy.tsf.commons.user;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techsophy.tsf.commons.acl.ResponseBaseModel;
import com.techsophy.tsf.commons.security.AwgmentTokenContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import java.util.Optional;
import static com.techsophy.tsf.commons.user.UtilsConstants.*;

@RequiredArgsConstructor
public class UserDetails
{
    private final WebClient webClient;
    private final String gatewayURL;
    private final ObjectMapper objectMapper;
    private final AwgmentTokenContext tokenContext = new AwgmentTokenContext();

    public UserDetails(String gatewayURL)
    {
        this.webClient=WebClient.builder().build();
        this.gatewayURL=gatewayURL;
        this.objectMapper=new ObjectMapper();
    }

    public Optional<String> getIssuer()
    {
        return tokenContext.getIssuer();
    }

    public Optional<String> getToken()
    {
        return tokenContext.getToken();
    }

    public Optional<String> getTokenUsername()
    {
        return tokenContext.getUsername();
    }

    public Optional<String> getUserId()
    {
        return tokenContext.getUserId();
    }

    public UserFormDataDefinition getUserDetails()
    {
        try
        {
            String result= webClient
                    .get()
                    .uri(gatewayURL + ACCOUNT_URL + "/loggedIn")
                    .header(HttpHeaders.AUTHORIZATION,"Bearer "+getToken().orElseThrow(() -> new SecurityException(UNABLE_TO_FETCH_TOKEN)))
                    .retrieve()
                    .bodyToMono(String.class)
                    .blockOptional()
                    .orElseThrow();
            ResponseBaseModel<UserFormDataDefinition> responseBaseModel= objectMapper.readValue(result, ResponseBaseModel.class);
            return objectMapper.convertValue(responseBaseModel.getData(),UserFormDataDefinition.class);
        }
        catch (WebClientResponseException | JsonProcessingException e)
        {
            throw new UserDetailsNotFoundException("error getting userDetails",e.getMessage());
        }
    }
}
