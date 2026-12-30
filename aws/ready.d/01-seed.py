#!/usr/bin/env python3
"""Creates the AWS resources spring-bill needs, like pulumi_aws_ecs does on AWS.

Runs on every start of the "aws" container; whatever already exists is left alone.
"""
import base64
import json

import boto3

BUCKET = "spring-bill"
MAIL_QUEUE = "bill-mail"
POOL_NAME = "bill"
POOL_ID = "eu-central-1_bill"
CLIENTS = {
    "electron-react-bill": "electron-react-bill://callback",
    "mob-react-bill": "mobreactbill://callback",
}
# The groups spring-bill reads as roles (@PreAuthorize on its controllers).
ROLES = ["ADMIN", "ADMINISTRATION", "MANAGER"]
# Local-only login. The tenant id is spring.flyway.placeholders.default_tenant_id; the tenant row itself has to be in
# the database already. For another tenant, change the user's custom:tenant-id (admin-update-user-attributes).
USER_EMAIL = "admin@bill.local"
USER_PASSWORD = "Localadmin1!"
TENANT_ID = "20c6abe6-01f3-4056-8d1c-a4b3130facd6"

# Same fields as the secrets on AWS, with dummy values. On AWS, ECS passes them to spring-bill as environment
# variables; locally the app takes these settings from config/application-local.yaml instead.
SECRETS = {
    "bill-postgres": {"username": "postgres", "password": "postgres"},
    "bill-spring-bill": {
        "BILL_AISEPOSLOVANJE_BASEURL": "http://localhost:9",
        "BILL_APIKEYENCRYPTIONKEY": base64.b64encode(b"dummy-key-for-local-use-only-32b").decode(),
        "BILL_EPOSLOVANJE_BASEURL": "http://localhost:9",
        "BILL_F1WEB_BASEURL": "http://localhost:9",
        "BILL_HUBRENDERCONCURRENCY": "1",
        "BILL_PONDI_BASEURL": "http://localhost:9",
        "BILL_STATEMENT_MAILENABLED": "false",
    },
}


def seed_s3():
    s3 = boto3.client("s3")
    if BUCKET not in [bucket["Name"] for bucket in s3.list_buckets()["Buckets"]]:
        s3.create_bucket(Bucket=BUCKET, CreateBucketConfiguration={"LocationConstraint": s3.meta.region_name})
    s3.put_bucket_lifecycle_configuration(Bucket=BUCKET, LifecycleConfiguration={"Rules": [
        {"ID": "expire-tmp", "Status": "Enabled", "Filter": {"Prefix": "tmp/"}, "Expiration": {"Days": 1}}]})


def seed_sqs():
    sqs = boto3.client("sqs")
    existing = [url.rsplit("/", 1)[1] for url in sqs.list_queues(QueueNamePrefix=MAIL_QUEUE).get("QueueUrls", [])]
    if MAIL_QUEUE in existing:
        return
    dlq_url = sqs.create_queue(QueueName=MAIL_QUEUE + "-dlq",
                               Attributes={"MessageRetentionPeriod": str(14 * 24 * 3600)})["QueueUrl"]
    dlq_arn = sqs.get_queue_attributes(QueueUrl=dlq_url, AttributeNames=["QueueArn"])["Attributes"]["QueueArn"]
    sqs.create_queue(QueueName=MAIL_QUEUE, Attributes={
        "VisibilityTimeout": "360",
        "MessageRetentionPeriod": str(4 * 24 * 3600),
        "RedrivePolicy": json.dumps({"deadLetterTargetArn": dlq_arn, "maxReceiveCount": 3}),
    })


def seed_cognito():
    cognito = boto3.client("cognito-idp")
    if POOL_ID not in [pool["Id"] for pool in cognito.list_user_pools(MaxResults=60)["UserPools"]]:
        cognito.create_user_pool(
            PoolName=POOL_NAME,
            UsernameAttributes=["email"],
            AutoVerifiedAttributes=["email"],
            AdminCreateUserConfig={"AllowAdminCreateUserOnly": True},
            Schema=[{"Name": "tenant-id", "AttributeDataType": "String", "Mutable": True,
                     "StringAttributeConstraints": {"MinLength": "36", "MaxLength": "36"}}],
            # Floci-only tags: fixed ids, so the app settings don't change when the volume is recreated.
            UserPoolTags={"floci:override-id": POOL_ID, "floci:override-cognito-client-id": "use-name"})

    clients = [c["ClientName"] for c in cognito.list_user_pool_clients(UserPoolId=POOL_ID, MaxResults=60)["UserPoolClients"]]
    for name, callback in CLIENTS.items():
        if name not in clients:
            cognito.create_user_pool_client(
                UserPoolId=POOL_ID, ClientName=name, GenerateSecret=False,
                SupportedIdentityProviders=["COGNITO"],
                AllowedOAuthFlowsUserPoolClient=True, AllowedOAuthFlows=["code"],
                AllowedOAuthScopes=["openid", "email", "profile"],
                CallbackURLs=[callback], LogoutURLs=[callback],
                # The password flow isn't enabled on AWS; here it lets you get a token with curl or the AWS CLI.
                ExplicitAuthFlows=["ALLOW_REFRESH_TOKEN_AUTH", "ALLOW_USER_PASSWORD_AUTH"])

    groups = [group["GroupName"] for group in cognito.list_groups(UserPoolId=POOL_ID)["Groups"]]
    for role in ROLES:
        if role not in groups:
            cognito.create_group(UserPoolId=POOL_ID, GroupName=role)

    try:
        cognito.admin_get_user(UserPoolId=POOL_ID, Username=USER_EMAIL)
    except cognito.exceptions.UserNotFoundException:
        cognito.admin_create_user(UserPoolId=POOL_ID, Username=USER_EMAIL, MessageAction="SUPPRESS", UserAttributes=[
            {"Name": "email", "Value": USER_EMAIL},
            {"Name": "email_verified", "Value": "true"},
            {"Name": "custom:tenant-id", "Value": TENANT_ID}])
    # Outside the check above, so a run that failed halfway is completed by the next one.
    cognito.admin_set_user_password(UserPoolId=POOL_ID, Username=USER_EMAIL, Password=USER_PASSWORD, Permanent=True)
    cognito.admin_add_user_to_group(UserPoolId=POOL_ID, Username=USER_EMAIL, GroupName="ADMIN")


def seed_secrets():
    secrets = boto3.client("secretsmanager")
    for name, value in SECRETS.items():
        try:
            secrets.create_secret(Name=name, SecretString=json.dumps(value))
        except secrets.exceptions.ResourceExistsException:
            pass


seed_s3()
seed_sqs()
seed_cognito()
seed_secrets()
print("AWS resources ready")
