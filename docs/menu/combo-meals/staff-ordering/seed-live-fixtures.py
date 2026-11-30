"""Populate only a new Stage 4 disposable cluster and exercise its checkout API."""

import hashlib
import http.cookiejar
import json
from pathlib import Path
import subprocess
import urllib.error
import urllib.request

DATABASE = [
    "psql", "-X", "-q", "-v", "ON_ERROR_STOP=1", "-h", "127.0.0.1",
    "-p", "55464", "-d", "stage4_acceptance",
]
TEST_PASSWORD = "stage4-synthetic-password"


def verify_disposable_database():
    result = subprocess.check_output(
        DATABASE + ["-Atc", "SHOW data_directory"], text=True
    ).strip()
    directory = Path(result)
    if (directory.name != "db" or directory.parent.parent != Path("/tmp")
            or not directory.parent.name.startswith("nakorn-stage4-")):
        raise SystemExit("Expected /tmp/nakorn-stage4-*/db on port 55464.")
    existing = subprocess.check_output(
        DATABASE + ["-Atc", "SELECT count(*) FROM restaurant_order"], text=True
    ).strip()
    if existing != "0":
        raise SystemExit("Expected a fresh database with no orders.")


def uid(n):
    return f'{n:08x}-0000-4000-8000-000000000001'

def sql(text):
    subprocess.run(DATABASE, input=text, text=True, check=True)

verify_disposable_database()
secret = subprocess.check_output(
    ["htpasswd", "-nbBC", "12", "stage4admin", TEST_PASSWORD], text=True
).strip().split(":", 1)[1].replace("$2y$", "$2a$")
category, collection, dish, regular, combo, second, component, group, option = [uid(i) for i in range(101,110)]
var, side, sidevar = [uid(i) for i in range(110,113)]
sql(f"""
INSERT INTO staff_user(id,username,password_hash,role,created_at,updated_at) VALUES
('{uid(90)}','stage4admin','{secret}','ADMIN',now(),now()),('{uid(91)}','stage4boh','{secret}','BOH',now(),now());
DELETE FROM restaurant_closed_date;
DELETE FROM restaurant_opening_hours;
INSERT INTO restaurant_opening_hours(id,day_of_week,opens_at,closes_at)
SELECT gen_random_uuid(), d, a::time,b::time FROM generate_series(1,7) d
CROSS JOIN (VALUES ('00:00','12:00'),('12:00','00:00')) hours(a,b);
UPDATE restaurant_settings SET ordering_paused=false;
INSERT INTO restaurant_holiday_definition(id,name,start_date,end_date,recurrence,surcharge_percentage)
VALUES ('{uid(92)}','Stage 4 Holiday',CURRENT_DATE-1,CURRENT_DATE+1,'ONE_TIME',15);
INSERT INTO menu_category(id,name,slug) VALUES ('{category}','Stage 4','stage4');
INSERT INTO menu_collection(id,name,slug,status) VALUES ('{collection}','Stage 4','stage4','PUBLISHED');
INSERT INTO menu_item(id,category_id,name,slug,description,status) VALUES
('{dish}','{category}','Stage 4 Pad Thai','stage4-pad','Fixture','PUBLISHED'),
('{side}','{category}','Stage 4 Rice','stage4-rice','Fixture','PUBLISHED');
INSERT INTO menu_item_variation(id,menu_item_id,name,price_minor,is_default) VALUES
('{var}','{dish}','Chicken',1990,true),('{regular}','{dish}','Vegetable',1590,false),
('{sidevar}','{side}','Standard',450,true);
INSERT INTO menu_collection_item(collection_id,menu_item_id) VALUES ('{collection}','{dish}'),('{collection}','{side}');
INSERT INTO combo_meal(id,name,override_price_minor,active,display_order,created_at,updated_at) VALUES
('{combo}','Stage 4 Family Combo',6990,true,0,now(),now()),
('{second}','Stage 4 Rice Combo',900,true,1,now(),now());
INSERT INTO combo_meal_component VALUES
('{component}','{combo}','{dish}','{var}','{collection}',2,0),
('{uid(113)}','{combo}','{side}','{sidevar}','{collection}',1,1),
('{uid(114)}','{second}','{side}','{sidevar}','{collection}',2,0);
INSERT INTO menu_option_group(id,code,name,selection_type) VALUES ('{group}','stage4-protein','Preparation','SINGLE');
INSERT INTO menu_item_option_group(menu_item_id,option_group_id,min_selections,max_selections) VALUES ('{dish}','{group}',1,1);
INSERT INTO menu_option(id,option_group_id,code,name) VALUES ('{option}','{group}','stage4-sauce','Sauce separately');
INSERT INTO menu_item_option_price VALUES ('{dish}','{group}','{option}',0);
INSERT INTO combo_meal_component_option VALUES ('{component}','{dish}','{group}','{option}',1);
""")
base='http://127.0.0.1:18444'
def client():
    return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
def request(opener,path,body=None,headers=None):
    try:
        with opener.open(urllib.request.Request(base+path,None if body is None else json.dumps(body).encode(),{'Content-Type':'application/json',**(headers or {})})) as result:
            return json.load(result)
    except urllib.error.HTTPError as error:
        raise RuntimeError(f'{path}: {error.code} {error.read().decode()}') from error
def csrf(opener,api):
    result=request(opener,api+'/csrf')
    return {result['headerName']:result['token']}
def staff(username):
    opener=client()
    headers=csrf(opener,'/api/identity')
    token=request(opener,'/api/identity/login',dict(username=username,password=TEST_PASSWORD),headers)['accessToken']
    return opener,{'Authorization':'Bearer '+token}
opener=client()
ordinary=dict(variationId=regular,collectionId=collection,quantity=1,expectedUnitPriceMinor=1590,selectedOptions=[dict(optionId=option,quantity=1)])
def family(quantity):
    return dict(comboId=combo, quantity=quantity)

cases=[[ordinary],[family(1)],[family(2)],[family(2),ordinary,dict(comboId=second,quantity=1)]]
for i,lines in enumerate(cases,1):
    headers=csrf(opener,'/api/orders')
    quote=request(opener,'/api/orders/quote',dict(items=lines),headers)
    result=request(opener,'/api/orders',dict(requestId=uid(i),trackingToken=hashlib.sha256(uid(i).encode()).hexdigest(),customerName='Stage 4 Fixture',phone='0400000000',notes='Synthetic acceptance order',items=lines,paymentMethod='PAY_AT_RESTAURANT',quotationToken=quote['quotationToken']),headers)
    assert result['totalMinor']==quote['totalMinor']
    print(i,result['totalMinor'],result['financialSnapshot']['holidaySurchargeMinor'])
sql(f"""
UPDATE restaurant_order SET payment_method='PAYPAL',paid_at=now(), status='ACCEPTED' WHERE id='{uid(4)}';
INSERT INTO order_payment(order_id,method,status,financial_status,confirmation_reference,updated_at)
VALUES ('{uid(4)}','PAYPAL','PAID','CAPTURED','STAGE4-TEST-CAPTURE',now());
""")
admin, headers=staff('stage4admin')
path='/api/staff/orders/'+uid(4)
before=request(admin,path,headers=headers)
sql(f"UPDATE combo_meal SET name='Stage 4 Renamed' WHERE id='{combo}'; DELETE FROM combo_meal WHERE id='{second}';")
after=request(admin,path,headers=headers)
assert before == after
boh, boh_headers=staff('stage4boh')
kitchen=request(boh,path,headers=boh_headers)
assert kitchen['customerName'] is None and kitchen['paymentReference'] is None
assert len(request(admin,'/api/staff/foh/orders?history=false',headers=headers)) == 4
print('V45 staff detail identical after rename/delete; BOH contact/payment reference masked; queue contains four orders')
