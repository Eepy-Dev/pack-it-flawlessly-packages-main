# API Gateway EFT

`api-gateway-openapi.yaml` defines an AWS HTTP API with a Cognito JWT authorizer and proxy routes for the four backend path prefixes. Each integration targets the EC2 Elastic IP through the public Nginx frontend, which forwards the path to the matching Compose service.

Create a CloudFront distribution whose origin is the EC2 Elastic IP on HTTP port 80. Use `index.html` as the default root object and redirect viewer requests to HTTPS. Before importing the API definition, replace `https://REEMPLAZAR_CLOUDFRONT_DOMAIN` in `x-amazon-apigateway-cors.allowOrigins` with the distribution domain, for example `https://d123example.cloudfront.net`. Import it as an HTTP API, create the `$default` stage with auto-deploy enabled, and copy the API invoke URL into `API_GATEWAY_BASE_URL` in the private `.env.aws` file on EC2. Preserve the `/packages/api/v1`, `/history/api/v1`, `/documents/api/v1`, and `/administrator/api/v1` paths; the JWT authorizer protects all routes.

The OAuth callback must be the CloudFront HTTPS URL with a trailing slash. Add that exact URL to the Cognito app client's allowed callback and sign-out URLs, enable the authorization-code grant, and allow the `openid` and `email` scopes. HTTP callbacks are supported only for loopback testing addresses.
